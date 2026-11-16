package de.papplic.ccr.common;

public class RuleViolationException extends RuntimeException {
    private final String code;

    public RuleViolationException(String message) {
        this("RULE_VIOLATION", message);
    }

    public RuleViolationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
