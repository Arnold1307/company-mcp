package de.adesso.ccr.common;

public class MergeRequestFailedException extends RuntimeException {
    public MergeRequestFailedException(String message) {
        super(message);
    }

    public MergeRequestFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
