package de.papplic.ccr.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityConfigCsrfPolicyTest {

    @Test
    void safeMethodsNeverRequireCsrf() {
        MockHttpServletRequest get = sessionRequest("GET");
        assertThat(SecurityConfig.requiresCsrfProtection(get)).isFalse();
    }

    @Test
    void unsafeSessionRequestWithoutBearerRequiresCsrf() {
        assertThat(SecurityConfig.requiresCsrfProtection(sessionRequest("POST"))).isTrue();
        assertThat(SecurityConfig.requiresCsrfProtection(sessionRequest("DELETE"))).isTrue();
    }

    @Test
    void patRequestIsExemptEvenWhenSessionCookieIsPresent() {
        MockHttpServletRequest request = sessionRequest("POST");
        request.addHeader("Authorization", "Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertThat(SecurityConfig.requiresCsrfProtection(request)).isFalse();
    }

    @Test
    void requestWithoutSessionIsExempt_serviceTokenSendersStillWork() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/events");
        request.addHeader("X-Company-Mcp-Token", "some-service-token");
        assertThat(SecurityConfig.requiresCsrfProtection(request)).isFalse();
    }

    private static MockHttpServletRequest sessionRequest(String method) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/v1/tokens");
        request.setSession(new org.springframework.mock.web.MockHttpSession());
        return request;
    }
}
