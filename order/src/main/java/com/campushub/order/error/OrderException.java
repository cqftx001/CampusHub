package com.campushub.order.error;

import com.campushub.shared.error.BaseException;

public class OrderException extends BaseException {

    public OrderException(OrderErrorCode errorCode) {
        super(errorCode);
    }

    public OrderException(OrderErrorCode errorCode, String customMessage) {
        super(errorCode, customMessage);
    }
}
