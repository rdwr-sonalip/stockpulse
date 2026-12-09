package com.stockpulse.ai;

public class AdvisorException extends RuntimeException {
    private final boolean retryable;

    public AdvisorException(String message) { this(message, null, true); }
    public AdvisorException(String message, Throwable cause) { this(message, cause, true); }

    private AdvisorException(String message, Throwable cause, boolean retryable) {
        super(message, cause);
        this.retryable = retryable;
    }

    public static AdvisorException permanent(String message) {
        return new AdvisorException(message, null, false);
    }

    public boolean isRetryable() { return retryable; }
}
