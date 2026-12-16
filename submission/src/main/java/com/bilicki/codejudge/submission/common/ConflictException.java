package com.bilicki.codejudge.submission.common;

public class ConflictException extends RuntimeException {
    public ConflictException(String resource) {
        super("%s is already taken".formatted(resource));
    }
}
