package de.papplic.ccr.gateway;

/**
 * Resolved model provider is not allowed for the data class (WS-03 {@code DATA_CLASS_NOT_ALLOWED}).
 */
public class DataClassNotAllowedException extends RuntimeException {

    public static final String CODE = "DATA_CLASS_NOT_ALLOWED";

    private final String alias;
    private final String provider;

    public DataClassNotAllowedException(String alias, String provider) {
        super("Provider '" + provider + "' is not allowed for alias '" + alias + "' at the requested data class.");
        this.alias = alias;
        this.provider = provider;
    }

    public String getAlias() {
        return alias;
    }

    public String getProvider() {
        return provider;
    }

    public String getCode() {
        return CODE;
    }
}
