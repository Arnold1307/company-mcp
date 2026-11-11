package de.papplic.ccr.gateway;

public class ProviderErrorException extends RuntimeException {

    public static final String CODE = "PROVIDER_ERROR";

    public ProviderErrorException(String message) {
        super(message);
    }

    public ProviderErrorException(String message, Throwable cause) {
        super(message, cause);
    }

    public String getCode() {
        return CODE;
    }
}
