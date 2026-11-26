package de.papplic.ccr.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Opt-in auf das KI-Gateway in company-mcp. Ohne Token bleiben Chat und Embeddings
 * beim konfigurierten Anbieter. {@code KANON_AI_GATEWAY_BASE_URL} endet auf {@code /llm};
 * {@link #openAiBaseUrl()} hängt {@code /v1} an, weil der OpenAI-Client {@code /chat/completions}
 * und {@code /embeddings} anhängt.
 */
@ConfigurationProperties("kanon.ai.gateway")
public class InternalAiGatewayProperties {

    private String token = "";
    private String tenantId = "";
    private String baseUrl = "";
    private String alias = "standard";
    private String dataClass = "vertraulich";

    public boolean isGateway() {
        return token != null && !token.isBlank();
    }

    public String openAiBaseUrl() {
        String url = baseUrl == null ? "" : baseUrl.trim();
        if (url.isBlank()) {
            throw new IllegalStateException("KANON_AI_GATEWAY_BASE_URL fehlt.");
        }
        url = url.replaceAll("/+$", "");
        if (!url.endsWith("/v1")) {
            url = url + "/v1";
        }
        return url;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }

    public String getDataClass() {
        return dataClass;
    }

    public void setDataClass(String dataClass) {
        this.dataClass = dataClass;
    }
}
