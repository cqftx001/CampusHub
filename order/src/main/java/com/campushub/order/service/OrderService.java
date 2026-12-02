package com.campushub.order.service;

import com.campushub.order.dto.CreateOrderRequest;
import com.campushub.order.dto.OrderRole;
import com.campushub.order.vo.OrderPageView;
import com.campushub.order.vo.OrderView;

import java.util.UUID;

public interface OrderService {

    OrderView reserve(UUID buyerAccountId, CreateOrderRequest request);

    OrderView cancel(UUID actorAccountId, UUID orderId);

    OrderView complete(UUID actorAccountId, UUID orderId);

    OrderView getOrder(UUID accountId, UUID orderId);

    OrderPageView listOrders(UUID accountId, OrderRole role, int page, int size);
}
