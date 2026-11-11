package de.papplic.ccr.gateway;

/**
 * No alias mapping exists for the requested alias × data class (WS-03 {@code UNKNOWN_ALIAS}).
 */
public class UnknownAliasException extends RuntimeException {

    public static final String CODE = "UNKNOWN_ALIAS";

    private final String alias;

    public UnknownAliasException(String alias) {
        super("Unknown model alias '" + alias + "' for the requested data class.");
        this.alias = alias;
    }

    public String getAlias() {
        return alias;
    }

    public String getCode() {
        return CODE;
    }
}
