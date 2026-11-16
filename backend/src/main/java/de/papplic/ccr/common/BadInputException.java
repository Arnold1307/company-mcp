package de.papplic.ccr.common;

public class BadInputException extends RuntimeException {
    private final String code;

    public BadInputException(String message) {
        this("BAD_INPUT", message);
    }

    public BadInputException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
