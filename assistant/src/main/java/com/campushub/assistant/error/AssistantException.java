package com.campushub.assistant.error;

import com.campushub.shared.error.BaseException;

public class AssistantException extends BaseException {

    public AssistantException(AssistantErrorCode errorCode) {
        super(errorCode);
    }
}
