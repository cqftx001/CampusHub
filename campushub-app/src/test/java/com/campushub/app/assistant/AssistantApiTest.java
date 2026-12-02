package com.campushub.app.assistant;

import com.campushub.assistant.service.AssistantService;
import com.campushub.assistant.vo.AssistantReply;
import com.campushub.assistant.vo.PendingAction;
import com.campushub.assistant.vo.PendingActionType;
import com.campushub.shared.security.AuthenticatedAccount;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AssistantApiTest {

    @Autowired private MockMvc mockMvc;
    @MockBean private AssistantService assistantService;

    @Test
    void chatRequiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/assistant/chat").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"hi\"}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(assistantService);
    }

    @Test
    void blankMessageIsRejected() throws Exception {
        mockMvc.perform(post("/api/assistant/chat").with(authenticatedAs(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"  \"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(assistantService);
    }

    @Test
    void chatUsesTheAccountFromTheTokenAndReturnsPendingActions() throws Exception {
        UUID me = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();
        when(assistantService.chat(me, "buy the desk")).thenReturn(new AssistantReply("Press Confirm.", List.of(
                new PendingAction(PendingActionType.PLACE_ORDER, listingId, "Desk", new BigDecimal("40.00"), "USD", null))));

        mockMvc.perform(post("/api/assistant/chat").with(authenticatedAs(me))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"buy the desk\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reply").value("Press Confirm."))
                .andExpect(jsonPath("$.data.actions[0].type").value("PLACE_ORDER"))
                .andExpect(jsonPath("$.data.actions[0].listingId").value(listingId.toString()));

        verify(assistantService).chat(me, "buy the desk");
    }

    private static RequestPostProcessor authenticatedAs(UUID accountId) {
        AuthenticatedAccount account = new AuthenticatedAccount(accountId, UUID.randomUUID(), Set.of("USER"));
        return SecurityMockMvcRequestPostProcessors.authentication(new UsernamePasswordAuthenticationToken(
                account, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
