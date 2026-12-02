package com.campushub.messaging.error;

import com.campushub.shared.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum MessagingErrorCode implements ErrorCode {

    CONVERSATION_NOT_FOUND("MESSAGING_1001", "Conversation was not found", HttpStatus.NOT_FOUND),
    LISTING_NOT_FOUND("MESSAGING_1002", "Listing was not found", HttpStatus.NOT_FOUND),
    LISTING_NOT_OPEN_FOR_CHAT("MESSAGING_1003", "Listing is not open for new conversations", HttpStatus.CONFLICT),
    SELF_CONVERSATION("MESSAGING_1004", "You cannot start a conversation on your own listing", HttpStatus.FORBIDDEN),
    INVALID_MESSAGE("MESSAGING_1005", "Message is invalid", HttpStatus.BAD_REQUEST),
    INVALID_MESSAGE_QUERY("MESSAGING_1006", "Message query is invalid", HttpStatus.BAD_REQUEST),
    ;

    private final String code;
    private final String message;
    private final HttpStatus status;

    MessagingErrorCode(String code, String message, HttpStatus status) {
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
