package com.stockpulse.ai;

public class AdvisorException extends RuntimeException {
    public AdvisorException(String message) { super(message); }
    public AdvisorException(String message, Throwable cause) { super(message, cause); }
}
