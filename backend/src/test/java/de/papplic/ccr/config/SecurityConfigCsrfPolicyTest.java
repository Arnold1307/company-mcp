package de.papplic.ccr.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityConfigCsrfPolicyTest {

    @Test
    void csrfCookieCarriesSecureAndSameSiteLaxByDefault() {
        CookieCsrfTokenRepository repo = new SecurityConfig().csrfTokenRepository(true);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/items");
        MockHttpServletResponse response = new MockHttpServletResponse();
        CsrfToken token = repo.generateToken(request);

        repo.saveToken(token, request, response);

        jakarta.servlet.http.Cookie cookie = response.getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getSecure()).isTrue();
        assertThat(cookie.isHttpOnly()).isFalse();
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
    }

    @Test
    void csrfCookieOmitsSecureWhenExplicitlyDisabled() {
        CookieCsrfTokenRepository repo = new SecurityConfig().csrfTokenRepository(false);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/items");
        MockHttpServletResponse response = new MockHttpServletResponse();
        CsrfToken token = repo.generateToken(request);

        repo.saveToken(token, request, response);

        jakarta.servlet.http.Cookie cookie = response.getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getSecure()).isFalse();
        assertThat(cookie.isHttpOnly()).isFalse();
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
    }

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
