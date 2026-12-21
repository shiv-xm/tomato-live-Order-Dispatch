package com.tomato.common.exception;

import org.springframework.http.HttpStatus;

public class ResourceNotFoundException extends TomatoException {
    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }
}

