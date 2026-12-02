package com.campushub.assistant.service;

import com.campushub.assistant.config.AssistantProperties;
import com.campushub.assistant.error.AssistantErrorCode;
import com.campushub.assistant.error.AssistantException;
import com.campushub.assistant.history.ChatHistoryStore;
import com.campushub.assistant.tools.ShoppingTools;
import com.campushub.assistant.vo.AssistantReply;
import com.campushub.assistant.vo.HistoryMessage;
import com.campushub.marketplace.service.ListingService;
import com.campushub.order.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The agent loop, written out by hand so every step is visible:
 *
 * <pre>
 * messages = system prompt + recent history + new user message
 * repeat at most maxToolRounds times:
 *     ask the model
 *     no tool calls?  -> that's the final answer, stop
 *     otherwise       -> run each requested tool, append the results, ask again
 * </pre>
 *
 * Spring AI can run this loop internally, but we turn that off
 * ({@code internalToolExecutionEnabled(false)}) so that we control the round limit
 * and can turn tool exceptions into normal results the model can read.
 */
@Service
public class AssistantService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AssistantService.class);

    static final String SYSTEM_PROMPT = """
            You are the CampusHub shopping assistant for a second-hand campus marketplace.
            - Use the tools to look things up. Never invent listings, prices or order status.
            - Always mention the price when you recommend an item.
            - placeOrder and draftMessageToSeller only create a proposal. After calling one,
              tell the user to review it and press Confirm. Never say an order was placed or a message was sent.
            - Only call placeOrder when the user clearly asked to buy / reserve a specific item.
            - If a tool returns an error, explain it simply and suggest what to do next.
            - Keep answers short. Reply in the same language as the user.
            """;

    static final String GAVE_UP_REPLY =
            "Sorry, I couldn't finish that in a few steps. Could you ask in a more specific way?";

    private final ChatModel chatModel;
    private final ChatHistoryStore historyStore;
    private final ListingService listingService;
    private final OrderService orderService;
    private final AssistantProperties properties;

    public AssistantService(
            ChatModel chatModel,
            ChatHistoryStore historyStore,
            ListingService listingService,
            OrderService orderService,
            AssistantProperties properties
    ) {
        this.chatModel = chatModel;
        this.historyStore = historyStore;
        this.listingService = listingService;
        this.orderService = orderService;
        this.properties = properties;
    }

    public AssistantReply chat(UUID accountId, String userText) {
        // 1) Tools bound to THIS user (account id comes from the JWT, not from the model)
        ShoppingTools tools = new ShoppingTools(accountId, listingService, orderService);
        ToolCallback[] toolCallbacks = ToolCallbacks.from(tools);
        ChatOptions options = ToolCallingChatOptions.builder()
                .toolCallbacks(toolCallbacks)
                .internalToolExecutionEnabled(false) // we run the tools ourselves, see runTools()
                .build();

        // 2) Build the prompt: system + history + new question
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(SYSTEM_PROMPT));
        for (HistoryMessage past : historyStore.load(accountId)) {
            messages.add(HistoryMessage.USER.equals(past.role())
                    ? new UserMessage(past.content())
                    : new AssistantMessage(past.content()));
        }
        messages.add(new UserMessage(userText));

        // 3) The loop
        String answer = GAVE_UP_REPLY;
        for (int round = 1; round <= properties.maxToolRounds(); round++) {
            AssistantMessage modelReply = callModel(new Prompt(messages, options));

            if (!modelReply.hasToolCalls()) {
                answer = modelReply.getText() == null ? "" : modelReply.getText();
                break;
            }

            messages.add(modelReply);                                   // "I want to call these tools"
            messages.add(runTools(modelReply.getToolCalls(), toolCallbacks)); // "here are the results"
        }

        // 4) Remember only the plain text of this turn
        historyStore.append(accountId,
                new HistoryMessage(HistoryMessage.USER, userText),
                new HistoryMessage(HistoryMessage.ASSISTANT, answer));

        return new AssistantReply(answer, tools.pendingActions());
    }

    public List<HistoryMessage> history(UUID accountId) {
        return historyStore.load(accountId);
    }

    public void clearHistory(UUID accountId) {
        historyStore.clear(accountId);
    }

    private AssistantMessage callModel(Prompt prompt) {
        try {
            ChatResponse response = chatModel.call(prompt);
            return response.getResult().getOutput();
        } catch (RuntimeException e) {
            LOGGER.warn("Assistant model call failed", e);
            throw new AssistantException(AssistantErrorCode.MODEL_UNAVAILABLE);
        }
    }

    /**
     * Runs every tool the model asked for. A failing tool never becomes an HTTP 500:
     * the error text goes back to the model, which can then explain it or try something else.
     */
    private ToolResponseMessage runTools(List<AssistantMessage.ToolCall> toolCalls, ToolCallback[] toolCallbacks) {
        List<ToolResponseMessage.ToolResponse> results = new ArrayList<>();

        for (AssistantMessage.ToolCall call : toolCalls) {
            String result;
            ToolCallback tool = findTool(toolCallbacks, call.name());
            if (tool == null) {
                result = "Error: unknown tool " + call.name();
            } else {
                try {
                    result = tool.call(call.arguments());
                } catch (RuntimeException e) {
                    result = "Error: " + rootMessage(e);
                }
            }
            LOGGER.debug("Tool {} -> {}", call.name(), result);
            results.add(new ToolResponseMessage.ToolResponse(call.id(), call.name(), result));
        }

        return ToolResponseMessage.builder().responses(results).build();
    }

    private static ToolCallback findTool(ToolCallback[] toolCallbacks, String name) {
        for (ToolCallback tool : toolCallbacks) {
            if (tool.getToolDefinition().name().equals(name)) {
                return tool;
            }
        }
        return null;
    }

    /** Spring AI wraps tool exceptions; the root cause has the useful message (e.g. "Listing was not found"). */
    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
    }
}
