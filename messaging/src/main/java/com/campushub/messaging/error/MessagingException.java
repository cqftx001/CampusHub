package com.campushub.messaging.error;

import com.campushub.shared.error.BaseException;

public class MessagingException extends BaseException {

    public MessagingException(MessagingErrorCode errorCode) {
        super(errorCode);
    }

    public MessagingException(MessagingErrorCode errorCode, String customMessage) {
        super(errorCode, customMessage);
    }
}
