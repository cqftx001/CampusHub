package com.campushub.app.order;

import com.campushub.order.domain.OrderStatus;
import com.campushub.order.dto.CreateOrderRequest;
import com.campushub.order.error.OrderErrorCode;
import com.campushub.order.error.OrderException;
import com.campushub.order.service.OrderService;
import com.campushub.order.vo.OrderView;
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
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderApiTest {

    @Autowired private MockMvc mockMvc;
    @MockBean private OrderService orderService;

    @Test
    void reservingRequiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(orderService);
    }

    @Test
    void missingListingIdIsRejected() throws Exception {
        mockMvc.perform(post("/api/orders").with(authenticatedAs(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(orderService);
    }

    @Test
    void reserveReturnsCreatedOrder() throws Exception {
        UUID buyerId = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();
        when(orderService.reserve(eq(buyerId), any(CreateOrderRequest.class))).thenReturn(new OrderView(
                UUID.randomUUID(), listingId, buyerId, UUID.randomUUID(), "Desk", new BigDecimal("80.00"), "USD",
                OrderStatus.RESERVED, null, null, null, Instant.now().plusSeconds(3600), 0, Instant.now(), Instant.now()));

        mockMvc.perform(post("/api/orders").with(authenticatedAs(buyerId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":\"" + listingId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("RESERVED"))
                .andExpect(jsonPath("$.data.listingId").value(listingId.toString()));
    }

    @Test
    void buyerCompletingGetsForbidden() throws Exception {
        UUID buyerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        when(orderService.complete(buyerId, orderId)).thenThrow(new OrderException(OrderErrorCode.ONLY_SELLER_CAN_COMPLETE));

        mockMvc.perform(post("/api/orders/{id}/complete", orderId).with(authenticatedAs(buyerId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ORDER_1003"));
    }

    private static RequestPostProcessor authenticatedAs(UUID accountId) {
        AuthenticatedAccount account = new AuthenticatedAccount(accountId, UUID.randomUUID(), Set.of("USER"));
        return SecurityMockMvcRequestPostProcessors.authentication(new UsernamePasswordAuthenticationToken(
                account, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
