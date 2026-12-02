package com.campushub.assistant.controller;

import com.campushub.assistant.dto.AssistantChatRequest;
import com.campushub.assistant.service.AssistantService;
import com.campushub.assistant.vo.AssistantReply;
import com.campushub.assistant.vo.HistoryMessage;
import com.campushub.shared.base.ResponseResult;
import com.campushub.shared.security.AuthenticatedAccount;
import com.campushub.shared.utils.RequestUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/assistant")
public class AssistantController {

    private final AssistantService assistantService;

    public AssistantController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    @PostMapping("/chat")
    public ResponseEntity<ResponseResult<AssistantReply>> chat(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @Valid @RequestBody AssistantChatRequest request,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);
        AssistantReply reply = assistantService.chat(account.accountId(), request.message().trim());

        return ResponseEntity.ok(ResponseResult.success(reply, requestId));
    }

    @GetMapping("/history")
    public ResponseEntity<ResponseResult<List<HistoryMessage>>> history(
            @AuthenticationPrincipal AuthenticatedAccount account,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);

        return ResponseEntity.ok(ResponseResult.success(assistantService.history(account.accountId()), requestId));
    }

    @DeleteMapping("/history")
    public ResponseEntity<ResponseResult<Void>> clearHistory(
            @AuthenticationPrincipal AuthenticatedAccount account,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);
        assistantService.clearHistory(account.accountId());

        return ResponseEntity.ok(ResponseResult.success(requestId));
    }
}
