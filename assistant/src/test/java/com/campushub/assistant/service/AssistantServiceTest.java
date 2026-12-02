package com.campushub.assistant.service;

import com.campushub.assistant.config.AssistantProperties;
import com.campushub.assistant.history.ChatHistoryStore;
import com.campushub.assistant.vo.AssistantReply;
import com.campushub.assistant.vo.HistoryMessage;
import com.campushub.assistant.vo.PendingActionType;
import com.campushub.marketplace.domain.ListingCondition;
import com.campushub.marketplace.domain.ListingStatus;
import com.campushub.marketplace.dto.ListingSearchCriteria;
import com.campushub.marketplace.error.MarketplaceErrorCode;
import com.campushub.marketplace.error.MarketplaceException;
import com.campushub.marketplace.service.ListingService;
import com.campushub.marketplace.vo.ListingPageView;
import com.campushub.marketplace.vo.ListingSummaryView;
import com.campushub.marketplace.vo.ListingView;
import com.campushub.order.service.OrderService;
import com.campushub.assistant.tools.ShoppingTools;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests the agent loop with a scripted fake model: no network, no API key, fully deterministic.
 */
class AssistantServiceTest {

    private final UUID me = UUID.randomUUID();
    private final UUID seller = UUID.randomUUID();
    private final UUID listingId = UUID.randomUUID();

    private ScriptedChatModel model;
    private ChatHistoryStore historyStore;
    private ListingService listingService;
    private OrderService orderService;
    private AssistantService service;

    @BeforeEach
    void setUp() {
        model = new ScriptedChatModel();
        historyStore = mock(ChatHistoryStore.class);
        listingService = mock(ListingService.class);
        orderService = mock(OrderService.class);
        service = new AssistantService(model, historyStore, listingService, orderService,
                new AssistantProperties(3, 20, Duration.ofHours(1)));
    }

    @Test
    void plainAnswerIsReturnedAndSavedToHistory() {
        model.reply("Hi! What are you looking for?");

        AssistantReply reply = service.chat(me, "hello");

        assertThat(reply.reply()).isEqualTo("Hi! What are you looking for?");
        assertThat(reply.actions()).isEmpty();
        verify(historyStore).append(eq(me),
                eq(new HistoryMessage("user", "hello")),
                eq(new HistoryMessage("assistant", "Hi! What are you looking for?")));
    }

    @Test
    void searchToolResultIsSentBackToTheModel() {
        when(listingService.searchActiveListings(any(), eq(0), anyInt())).thenReturn(page(summary("Desk lamp", "12.00")));
        model.toolCall("searchListings", "{\"keyword\":\"lamp\",\"maxPrice\":20}");
        model.reply("Found a desk lamp for $12.");

        AssistantReply reply = service.chat(me, "lamp under 20?");

        assertThat(reply.reply()).isEqualTo("Found a desk lamp for $12.");
        ArgumentCaptor<ListingSearchCriteria> criteria = ArgumentCaptor.forClass(ListingSearchCriteria.class);
        verify(listingService).searchActiveListings(criteria.capture(), eq(0), eq(5));
        assertThat(criteria.getValue().keyword()).isEqualTo("lamp");
        assertThat(criteria.getValue().maximumPrice()).isEqualByComparingTo("20");

        // second model call must contain the tool result
        ToolResponseMessage toolResult = model.lastToolResponse();
        assertThat(toolResult.getResponses().get(0).responseData()).contains("Desk lamp");
    }

    @Test
    void placeOrderOnlyCreatesAPendingActionAndNeverOrders() {
        when(listingService.getActiveListing(listingId)).thenReturn(listing(seller));
        model.toolCall("placeOrder", "{\"listingId\":\"" + listingId + "\",\"pickupNote\":\"library 5pm\"}");
        model.reply("Please press Confirm to reserve it.");

        AssistantReply reply = service.chat(me, "buy it");

        assertThat(reply.actions()).hasSize(1);
        assertThat(reply.actions().get(0).type()).isEqualTo(PendingActionType.PLACE_ORDER);
        assertThat(reply.actions().get(0).listingId()).isEqualTo(listingId);
        assertThat(reply.actions().get(0).text()).isEqualTo("library 5pm");
        verifyNoInteractions(orderService); // the write happens only after the user confirms in the UI
    }

    @Test
    void cannotOrderOwnListing() {
        when(listingService.getActiveListing(listingId)).thenReturn(listing(me));
        model.toolCall("placeOrder", "{\"listingId\":\"" + listingId + "\"}");
        model.reply("That's your own listing.");

        AssistantReply reply = service.chat(me, "buy it");

        assertThat(reply.actions()).isEmpty();
        assertThat(model.lastToolResponse().getResponses().get(0).responseData()).contains("own listing");
    }

    @Test
    void draftMessageCreatesSendMessageAction() {
        when(listingService.getActiveListing(listingId)).thenReturn(listing(seller));
        model.toolCall("draftMessageToSeller", "{\"listingId\":\"" + listingId + "\",\"message\":\"Is it still available?\"}");
        model.reply("Here is a draft.");

        AssistantReply reply = service.chat(me, "ask the seller if it's available");

        assertThat(reply.actions()).singleElement().satisfies(action -> {
            assertThat(action.type()).isEqualTo(PendingActionType.SEND_MESSAGE);
            assertThat(action.text()).isEqualTo("Is it still available?");
        });
    }

    @Test
    void toolExceptionIsReturnedToTheModelInsteadOf500() {
        when(listingService.getActiveListing(listingId))
                .thenThrow(new MarketplaceException(MarketplaceErrorCode.LISTING_NOT_FOUND));
        model.toolCall("getListing", "{\"listingId\":\"" + listingId + "\"}");
        model.reply("That item is no longer available.");

        AssistantReply reply = service.chat(me, "details?");

        assertThat(reply.reply()).isEqualTo("That item is no longer available.");
        assertThat(model.lastToolResponse().getResponses().get(0).responseData()).startsWith("Error:");
    }

    @Test
    void loopStopsAfterMaxToolRounds() {
        when(orderService.listOrders(any(), any(), anyInt(), anyInt())).thenReturn(
                new com.campushub.order.vo.OrderPageView(List.of(), 0, 10, 0, 0, false, false));
        for (int i = 0; i < 10; i++) {
            model.toolCall("myOrders", "{}");
        }

        AssistantReply reply = service.chat(me, "orders?");

        assertThat(model.calls).isEqualTo(3); // maxToolRounds
        assertThat(reply.reply()).isEqualTo(AssistantService.GAVE_UP_REPLY);
    }

    @Test
    void modelFailureBecomesServiceUnavailable() {
        model.fail();

        assertThatThrownBy(() -> service.chat(me, "hi"))
                .hasMessageContaining("temporarily unavailable");
    }

    @Test
    void noToolLetsTheModelChooseTheUser() {
        ToolCallback[] callbacks = ToolCallbacks.from(new ShoppingTools(me, listingService, orderService));

        assertThat(callbacks).hasSize(5);
        for (ToolCallback callback : callbacks) {
            String schema = callback.getToolDefinition().inputSchema().toLowerCase();
            assertThat(schema).doesNotContain("accountid").doesNotContain("userid").doesNotContain("buyerid");
        }
    }

    // ------------------------------------------------------------------ fixtures

    private ListingView listing(UUID sellerId) {
        return new ListingView(listingId, sellerId, null, null, "IKEA desk", "Good desk", null,
                ListingCondition.GOOD, new BigDecimal("40.00"), "USD", "North campus", null,
                List.of(), ListingStatus.ACTIVE, 0, Instant.now(), Instant.now());
    }

    private ListingSummaryView summary(String title, String price) {
        return new ListingSummaryView(UUID.randomUUID(), null, null, title, ListingCondition.GOOD,
                new BigDecimal(price), "USD", "Library", null, null, Instant.now());
    }

    private static ListingPageView page(ListingSummaryView... items) {
        return new ListingPageView(List.of(items), 0, 5, items.length, 1, false, false);
    }

    /** Returns pre-scripted answers in order and records what it was sent. */
    static class ScriptedChatModel implements ChatModel {

        private final Deque<Object> script = new ArrayDeque<>();
        private final List<Prompt> prompts = new ArrayList<>();
        int calls;

        void reply(String text) {
            script.add(new AssistantMessage(text));
        }

        void toolCall(String name, String argumentsJson) {
            script.add(AssistantMessage.builder()
                    .content("")
                    .toolCalls(List.of(new AssistantMessage.ToolCall("call-" + script.size(), "function", name, argumentsJson)))
                    .build());
        }

        void fail() {
            script.add(new RuntimeException("connection refused"));
        }

        ToolResponseMessage lastToolResponse() {
            List<Message> messages = prompts.get(prompts.size() - 1).getInstructions();
            for (int i = messages.size() - 1; i >= 0; i--) {
                if (messages.get(i) instanceof ToolResponseMessage toolResponse) {
                    return toolResponse;
                }
            }
            throw new AssertionError("no tool response sent to the model");
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            calls++;
            prompts.add(prompt.copy());
            Object next = script.poll();
            if (next instanceof RuntimeException e) {
                throw e;
            }
            return new ChatResponse(List.of(new Generation((AssistantMessage) next)));
        }
    }
}
