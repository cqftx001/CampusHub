package com.campushub.assistant.error;

import com.campushub.shared.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum AssistantErrorCode implements ErrorCode {

    MODEL_UNAVAILABLE("ASSISTANT_1001", "The assistant is temporarily unavailable, please try again later",
            HttpStatus.SERVICE_UNAVAILABLE),
    ;

    private final String code;
    private final String message;
    private final HttpStatus status;

    AssistantErrorCode(String code, String message, HttpStatus status) {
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
