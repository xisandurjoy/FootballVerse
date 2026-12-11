package com.footballverse.exception;

import org.springframework.http.HttpStatus;

public final class GameError extends RuntimeException {
    private final HttpStatus status;
    public GameError(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }
    public HttpStatus status() { return status; }
    public static GameError conflict(String message) { return new GameError(HttpStatus.CONFLICT, message); }
    public static GameError forbidden(String message) { return new GameError(HttpStatus.FORBIDDEN, message); }
    public static GameError invalid(String message) { return new GameError(HttpStatus.BAD_REQUEST, message); }
}
