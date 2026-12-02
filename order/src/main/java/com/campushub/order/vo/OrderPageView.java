package com.campushub.order.vo;

import java.util.List;

public record OrderPageView(
        List<OrderView> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious
) {
}
