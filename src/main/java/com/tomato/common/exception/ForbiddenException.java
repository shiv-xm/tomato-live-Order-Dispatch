package com.tomato.common.exception;

import org.springframework.http.HttpStatus;

public class ForbiddenException extends TomatoException {
    public ForbiddenException(String message) {
        super(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }
}

