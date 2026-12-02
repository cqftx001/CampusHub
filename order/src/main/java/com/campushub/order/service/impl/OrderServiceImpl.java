package com.campushub.order.service.impl;

import com.campushub.marketplace.api.ListingReservations;
import com.campushub.marketplace.api.ListingSnapshot;
import com.campushub.order.domain.PurchaseOrder;
import com.campushub.order.dto.CreateOrderRequest;
import com.campushub.order.dto.OrderRole;
import com.campushub.order.error.OrderErrorCode;
import com.campushub.order.error.OrderException;
import com.campushub.order.repository.OrderRepository;
import com.campushub.order.service.OrderService;
import com.campushub.order.vo.OrderPageView;
import com.campushub.order.vo.OrderView;
import jakarta.persistence.EntityManager;
import com.campushub.order.event.OrderReservedEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 防超卖思路（一行概括）：先对 listing 行加 FOR UPDATE 行锁，把同一商品的并发下单串行化；
 * 再由 orders.active_listing_id 唯一约束兜底。两步在同一个本地事务里提交。
 *
 * <p>Why pessimistic, not optimistic: a popular listing is a single hot row with
 * many writers at once. With optimistic locking every loser does the whole
 * transaction and fails at commit with a version error; with a row lock losers
 * just wait a few milliseconds, then read RESERVED and get a clean 409.
 * The lock is held only for a handful of primary-key statements, so throughput
 * is not a concern at campus scale.</p>
 */
@Service
@Transactional(readOnly = true)
public class OrderServiceImpl implements OrderService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final OrderRepository orderRepository;
    private final ListingReservations listingReservations;
    private final EntityManager entityManager;
    private final Duration reservationTtl;
    private final ApplicationEventPublisher eventPublisher;

    public OrderServiceImpl(
            OrderRepository orderRepository,
            ListingReservations listingReservations,
            EntityManager entityManager,
            @Value("${campushub.order.reservation-ttl:2h}") Duration reservationTtl,
            ApplicationEventPublisher eventPublisher
    ) {
        this.orderRepository = orderRepository;
        this.listingReservations = listingReservations;
        this.entityManager = entityManager;
        this.reservationTtl = reservationTtl;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public OrderView reserve(UUID buyerAccountId, CreateOrderRequest request) {
        Objects.requireNonNull(buyerAccountId, "Buyer account ID cannot be null");
        Objects.requireNonNull(request, "Create order request cannot be null");

        UUID listingId = request.listingId();

        return translateConcurrencyFailures(() -> {
            // 1) 行锁：同一商品的并发请求在这里排队
            listingReservations.lockForUpdate(listingId);

            // 2) 幂等：同一买家重复提交（网络重试/双击）直接返回已有订单
            Optional<PurchaseOrder> active = orderRepository.findByActiveListingId(listingId);
            if (active.isPresent() && active.get().getBuyerAccountId().equals(buyerAccountId)) {
                return OrderView.from(active.get());
            }

            // 3) 状态机校验 ACTIVE → RESERVED（自购/已被预订都会抛 409/403）
            ListingSnapshot reserved = listingReservations.reserve(listingId, buyerAccountId);

            // 4) 价格快照落库；唯一约束是最后一道防线
            PurchaseOrder order = new PurchaseOrder(
                    listingId,
                    buyerAccountId,
                    reserved.sellerAccountId(),
                    reserved.title(),
                    reserved.price(),
                    reserved.currency(),
                    request.pickupNote(),
                    Instant.now().plus(reservationTtl)
            );

            PurchaseOrder saved = orderRepository.saveAndFlush(order);

            // 5) 事务提交后再发延迟消息（见 OrderReservedEventListener）。
            //    如果现在就发，事务万一回滚，消费者会收到一个不存在的订单。
            eventPublisher.publishEvent(new OrderReservedEvent(saved.getId()));

            return OrderView.from(saved);
        });
    }

    @Override
    @Transactional
    public OrderView cancel(UUID actorAccountId, UUID orderId) {
        return transition(actorAccountId, orderId, order -> {
            order.cancel(actorAccountId);
            listingReservations.releaseReservation(order.getListingId());
        });
    }

    @Override
    @Transactional
    public OrderView complete(UUID actorAccountId, UUID orderId) {
        return transition(actorAccountId, orderId, order -> {
            order.complete(actorAccountId);
            listingReservations.markSold(order.getListingId());
        });
    }

    /*
     * 预占超时取消：MQ 消费者（主路径）和兜底扫表任务都调用它，每次一个订单一个独立事务。
     * 同一个订单可能被调用多次（消息重投、扫表和消息撞上），所以必须幂等。
     * 和用户 cancel/complete 走同一套锁顺序（listing → order），所以：
     *   - 卖家刚好同时点了"完成"：谁先拿到 listing 行锁谁赢，后来的那个 refresh 后看到
     *     状态已不是 RESERVED，直接放弃。
     *   - 消息和扫表同时处理同一订单 / 消息重复投递：第二个拿到锁后发现已经是 CANCELLED，直接放弃。
     * 所以不需要分布式锁。返回 true 表示这次真的取消了。
     */
    @Override
    @Transactional
    public boolean expireIfDue(UUID orderId, Instant now) {
        Objects.requireNonNull(orderId, "Order ID cannot be null");
        Objects.requireNonNull(now, "Now cannot be null");

        PurchaseOrder order = orderRepository.findById(orderId).orElse(null);
        if (order == null || !order.isExpired(now)) {
            return false;
        }

        listingReservations.lockForUpdate(order.getListingId());
        refresh(order);

        // 拿到锁之后再检查一次：期间可能已被买家取消 / 卖家完成 / 别的实例处理掉
        if (!order.isExpired(now)) {
            return false;
        }

        order.expire(now);
        listingReservations.releaseReservation(order.getListingId());
        orderRepository.saveAndFlush(order);
        return true;
    }

    @Override
    public OrderView getOrder(UUID accountId, UUID orderId) {
        PurchaseOrder order = findVisibleOrder(accountId, orderId);
        return OrderView.from(order);
    }

    @Override
    public OrderPageView listOrders(UUID accountId, OrderRole role, int page, int size) {
        Objects.requireNonNull(accountId, "Account ID cannot be null");

        if (page < 0 || size < 1 || size > 50) {
            throw new OrderException(OrderErrorCode.INVALID_ORDER_QUERY, "Page must be >= 0 and size between 1 and 50");
        }

        PageRequest pageRequest = PageRequest.of(page, size, NEWEST_FIRST);
        Page<PurchaseOrder> result = role == OrderRole.SELLER
                ? orderRepository.findBySellerAccountId(accountId, pageRequest)
                : orderRepository.findByBuyerAccountId(accountId, pageRequest);

        return new OrderPageView(
                result.getContent().stream().map(OrderView::from).toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasNext(),
                result.hasPrevious()
        );
    }

    // --- helper ---

    private interface Transition {
        void apply(PurchaseOrder order);
    }

    /*
     * 锁顺序固定为 listing → order，避免与 reserve 形成死锁：
     *   1. 无锁读取订单，拿到 listingId（listingId 不可变，读旧值也安全）
     *   2. 锁 listing 行 —— 同一商品的 reserve / cancel / complete 全部串行
     *   3. refresh 订单，拿到锁后最新的状态再做状态机校验
     */
    private OrderView transition(UUID actorAccountId, UUID orderId, Transition transition) {
        Objects.requireNonNull(actorAccountId, "Actor account ID cannot be null");
        Objects.requireNonNull(orderId, "Order ID cannot be null");

        return translateConcurrencyFailures(() -> {
            PurchaseOrder unlocked = findVisibleOrder(actorAccountId, orderId);

            listingReservations.lockForUpdate(unlocked.getListingId());

            PurchaseOrder order = unlocked;
            refresh(order);

            transition.apply(order);
            return OrderView.from(orderRepository.saveAndFlush(order));
        });
    }

    /*
     * 坑：步骤 1 已把订单读进一级缓存（persistence context）。拿到行锁后再 findById
     * 返回的是同一个旧对象，看不到别的事务刚提交的状态。必须 refresh 重新读库。
     */
    private void refresh(PurchaseOrder order) {
        entityManager.refresh(order);
    }

    private PurchaseOrder findVisibleOrder(UUID accountId, UUID orderId) {
        PurchaseOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderException(OrderErrorCode.ORDER_NOT_FOUND));

        if (!order.isParticipant(accountId)) {
            throw new OrderException(OrderErrorCode.ORDER_NOT_FOUND);
        }

        return order;
    }

    private static <T> T translateConcurrencyFailures(Supplier<T> action) {
        try {
            return action.get();
        } catch (PessimisticLockingFailureException exception) {
            throw new OrderException(OrderErrorCode.ORDER_BUSY);
        } catch (DataIntegrityViolationException exception) {
            if (isActiveReservationConflict(exception)) {
                throw new OrderException(OrderErrorCode.LISTING_ALREADY_RESERVED);
            }
            throw exception;
        }
    }

    private static boolean isActiveReservationConflict(DataIntegrityViolationException exception) {
        String message = String.valueOf(exception.getMostSpecificCause().getMessage());
        return message.toLowerCase(java.util.Locale.ROOT).contains("uk_orders_active_listing");
    }
}
