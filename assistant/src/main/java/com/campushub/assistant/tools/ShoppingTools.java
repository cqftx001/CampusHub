package com.campushub.assistant.tools;

import com.campushub.assistant.vo.PendingAction;
import com.campushub.assistant.vo.PendingActionType;
import com.campushub.marketplace.domain.ListingCondition;
import com.campushub.marketplace.dto.ListingSearchCriteria;
import com.campushub.marketplace.service.ListingService;
import com.campushub.marketplace.vo.ListingPageView;
import com.campushub.marketplace.vo.ListingView;
import com.campushub.order.dto.OrderRole;
import com.campushub.order.service.OrderService;
import com.campushub.order.vo.OrderView;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The tools the model is allowed to call.
 *
 * <p><b>A new instance is created for every chat request</b>, with the caller's account id taken
 * from the JWT. The account id is a Java field, never a tool parameter, so the model has no way
 * to act as another user, even if a prompt injection asks it to.</p>
 *
 * <p>Read tools call the existing services directly. Write tools (place order, send message)
 * do NOT write anything: they only validate and record a {@link PendingAction} that the user
 * has to confirm in the UI.</p>
 */
public class ShoppingTools {

    private static final int SEARCH_LIMIT = 5;
    private static final int ORDER_LIMIT = 10;
    private static final int MAX_MESSAGE_LENGTH = 2000;
    private static final int MAX_PICKUP_NOTE_LENGTH = 500;

    private final UUID accountId;
    private final ListingService listingService;
    private final OrderService orderService;
    private final List<PendingAction> pendingActions = new ArrayList<>();

    public ShoppingTools(UUID accountId, ListingService listingService, OrderService orderService) {
        this.accountId = accountId;
        this.listingService = listingService;
        this.orderService = orderService;
    }

    public List<PendingAction> pendingActions() {
        return List.copyOf(pendingActions);
    }

    // ---------------------------------------------------------------- read tools

    @Tool(description = "Search items for sale on the campus marketplace. Returns at most 5 matches.")
    public List<ListingCard> searchListings(
            @ToolParam(required = false, description = "Words to search in the title, e.g. 'desk lamp'") String keyword,
            @ToolParam(required = false, description = "Maximum price in USD") Double maxPrice,
            @ToolParam(required = false, description = "One of NEW, OPEN_BOX, LIKE_NEW, GOOD, FAIR, FOR_PARTS_OR_NOT_WORKING") String condition
    ) {
        ListingSearchCriteria criteria = new ListingSearchCriteria(
                blankToNull(keyword),
                null,
                null,
                parseCondition(condition),
                null,
                maxPrice == null ? null : BigDecimal.valueOf(maxPrice)
        );
        ListingPageView page = listingService.searchActiveListings(criteria, 0, SEARCH_LIMIT);

        return page.items().stream()
                .map(item -> new ListingCard(
                        item.id(),
                        item.title(),
                        item.price(),
                        item.currency(),
                        item.condition().name(),
                        item.location(),
                        item.category() == null ? null : item.category().displayName()))
                .toList();
    }

    @Tool(description = "Get full details of one listing (description, seller, delivery method) by its id.")
    public ListingDetail getListing(@ToolParam(description = "Listing id (UUID) from searchListings") String listingId) {
        ListingView listing = listingService.getActiveListing(UUID.fromString(listingId));

        return new ListingDetail(
                listing.id(),
                listing.title(),
                listing.description(),
                listing.price(),
                listing.currency(),
                listing.condition().name(),
                listing.location(),
                listing.deliveryMethod() == null ? null : listing.deliveryMethod().name(),
                listing.sellerAccountId().equals(accountId));
    }

    @Tool(description = "List the current user's most recent orders as a buyer (newest first).")
    public List<OrderCard> myOrders() {
        return orderService.listOrders(accountId, OrderRole.BUYER, 0, ORDER_LIMIT).items().stream()
                .map(OrderCard::from)
                .toList();
    }

    // ---------------------------------------------------------------- write tools (need confirmation)

    @Tool(description = "Propose reserving (ordering) a listing for the current user. "
            + "This does NOT place the order: the user must click Confirm in the app.")
    public String placeOrder(
            @ToolParam(description = "Listing id (UUID)") String listingId,
            @ToolParam(required = false, description = "Optional pickup note for the seller, e.g. 'Can meet at the library after 5pm'") String pickupNote
    ) {
        ListingView listing = listingService.getActiveListing(UUID.fromString(listingId));
        if (listing.sellerAccountId().equals(accountId)) {
            return "Not allowed: this is the user's own listing.";
        }
        String note = blankToNull(pickupNote);
        if (note != null && note.length() > MAX_PICKUP_NOTE_LENGTH) {
            return "Pickup note is too long (max " + MAX_PICKUP_NOTE_LENGTH + " characters).";
        }

        addPending(new PendingAction(PendingActionType.PLACE_ORDER, listing.id(), listing.title(),
                listing.price(), listing.currency(), note));
        return "Order proposal created. Tell the user to click Confirm to reserve it. Nothing has been ordered yet.";
    }

    @Tool(description = "Draft a chat message to the seller of a listing. "
            + "This does NOT send it: the user must click Confirm in the app.")
    public String draftMessageToSeller(
            @ToolParam(description = "Listing id (UUID)") String listingId,
            @ToolParam(description = "The message text, written as the user, polite and short") String message
    ) {
        ListingView listing = listingService.getActiveListing(UUID.fromString(listingId));
        if (listing.sellerAccountId().equals(accountId)) {
            return "Not allowed: the user is the seller of this listing.";
        }
        String text = blankToNull(message);
        if (text == null) {
            return "Message cannot be empty.";
        }
        if (text.length() > MAX_MESSAGE_LENGTH) {
            return "Message is too long (max " + MAX_MESSAGE_LENGTH + " characters).";
        }

        addPending(new PendingAction(PendingActionType.SEND_MESSAGE, listing.id(), listing.title(),
                listing.price(), listing.currency(), text));
        return "Draft created. Tell the user to review it and click Confirm to send. Nothing has been sent yet.";
    }

    // ---------------------------------------------------------------- helpers

    /** Same type + same listing: keep only the latest proposal. */
    private void addPending(PendingAction action) {
        pendingActions.removeIf(existing ->
                existing.type() == action.type() && existing.listingId().equals(action.listingId()));
        pendingActions.add(action);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ListingCondition parseCondition(String condition) {
        String value = blankToNull(condition);
        return value == null ? null : ListingCondition.valueOf(value.toUpperCase(Locale.ROOT));
    }

    // ---------------------------------------------------------------- what the model sees
    // Small records instead of full entities/views: fewer tokens, and no fields the model doesn't need.

    public record ListingCard(UUID id, String title, BigDecimal price, String currency,
                              String condition, String location, String category) {
    }

    public record ListingDetail(UUID id, String title, String description, BigDecimal price, String currency,
                                String condition, String location, String deliveryMethod, boolean isMyOwnListing) {
    }

    public record OrderCard(UUID orderId, UUID listingId, String listingTitle, BigDecimal price,
                            String currency, String status, Instant createdAt) {

        static OrderCard from(OrderView order) {
            return new OrderCard(order.id(), order.listingId(), order.listingTitle(), order.price(),
                    order.currency(), order.status().name(), order.createdAt());
        }
    }
}
