package de.papplic.ccr.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashMap;
import java.util.Map;

@ConfigurationProperties(prefix = "gateway.providers")
public class GatewayProviderProperties {

    /**
     * Provider display name (as stored in {@code tpr_model_approval.provider}) → OpenAI-compatible base URL.
     */
    private Map<String, String> baseUrls = new HashMap<>();

    public Map<String, String> getBaseUrls() {
        return baseUrls;
    }

    public void setBaseUrls(Map<String, String> baseUrls) {
        this.baseUrls = baseUrls != null ? baseUrls : new HashMap<>();
    }
}
