package com.campushub.order.controller;

import com.campushub.order.dto.CreateOrderRequest;
import com.campushub.order.dto.OrderRole;
import com.campushub.order.service.OrderService;
import com.campushub.order.vo.OrderPageView;
import com.campushub.order.vo.OrderView;
import com.campushub.shared.base.ResponseResult;
import com.campushub.shared.security.AuthenticatedAccount;
import com.campushub.shared.utils.RequestUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<ResponseResult<OrderView>> reserve(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @Valid @RequestBody CreateOrderRequest request,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);
        OrderView order = orderService.reserve(account.accountId(), request);

        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseResult.success(order, requestId));
    }

    @GetMapping
    public ResponseEntity<ResponseResult<OrderPageView>> listOrders(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @RequestParam(defaultValue = "BUYER") OrderRole role,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "Page must not be negative") int page,
            @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "Page size must be positive")
            @Max(value = 50, message = "Page size cannot exceed 50") int size,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);
        OrderPageView orders = orderService.listOrders(account.accountId(), role, page, size);

        return ResponseEntity.ok(ResponseResult.success(orders, requestId));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<ResponseResult<OrderView>> getOrder(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @PathVariable UUID orderId,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);

        return ResponseEntity.ok(ResponseResult.success(orderService.getOrder(account.accountId(), orderId), requestId));
    }

    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<ResponseResult<OrderView>> cancel(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @PathVariable UUID orderId,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);

        return ResponseEntity.ok(ResponseResult.success(orderService.cancel(account.accountId(), orderId), requestId));
    }

    @PostMapping("/{orderId}/complete")
    public ResponseEntity<ResponseResult<OrderView>> complete(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @PathVariable UUID orderId,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);

        return ResponseEntity.ok(ResponseResult.success(orderService.complete(account.accountId(), orderId), requestId));
    }
}
