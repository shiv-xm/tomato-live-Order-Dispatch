package com.tomato.common.exception;

import org.springframework.http.HttpStatus;

public class ConflictException extends TomatoException {
    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, "CONFLICT", message);
    }

    public ConflictException(String errorCode, String message) {
        super(HttpStatus.CONFLICT, errorCode, message);
    }
}

