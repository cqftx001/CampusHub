package com.campushub.order.error;

import com.campushub.shared.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum OrderErrorCode implements ErrorCode {

    ORDER_NOT_FOUND("ORDER_1001", "Order was not found", HttpStatus.NOT_FOUND),
    INVALID_ORDER_TRANSITION("ORDER_1002", "Order status transition is not allowed", HttpStatus.CONFLICT),
    ONLY_SELLER_CAN_COMPLETE("ORDER_1003", "Only the seller can complete the order", HttpStatus.FORBIDDEN),
    LISTING_ALREADY_RESERVED("ORDER_1004", "Listing already has an active reservation", HttpStatus.CONFLICT),
    ORDER_BUSY("ORDER_1005", "Listing is being processed by another request, please retry", HttpStatus.CONFLICT),
    INVALID_ORDER_QUERY("ORDER_1006", "Order query is invalid", HttpStatus.BAD_REQUEST),
    ;

    private final String code;
    private final String message;
    private final HttpStatus status;

    OrderErrorCode(String code, String message, HttpStatus status) {
        this.code = code;
        this.message = message;
        this.status = status;
    }

    @Override
    public String getCode() {
        return code;
    }

    @Override
    public String getMessage() {
        return message;
    }

    @Override
    public HttpStatus getHttpStatus() {
        return status;
    }
}
