package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * End-to-end oracle for how a {@code ResponseCookie} reaches the wire: {@code HttpOnly} and
 * {@code SameSite} exactly as built, {@code Secure} only when the cookie asks for it and the server does
 * not relax it.
 *
 * <p>Pins {@code WEB-CORE-DISPATCH-12} and {@code WEB-CORE-DISPATCH-15}.
 */
@DisplayName("Response cookies on the wire")
class ResponseCookieEndToEndTest {

    private KekropWeb web;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    private static @NotNull KekropWebConfig config(boolean secureCookiesRelaxed) {
        return KekropWebConfig.builder().port(0).secureCookiesRelaxed(secureCookiesRelaxed).build();
    }

    private String setCookieOf(String name, boolean relaxed) throws Exception {
        web = KekropWeb.start(config(relaxed));
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://localhost:"
                                                            + web.port()
                                                            + EndToEndRouteRegistrar
                                                                    .COOKIE_PROBE_PATH))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            List<String> cookies = response.headers().allValues("Set-Cookie");
            return cookies.stream()
                    .filter(c -> c.startsWith(name + "="))
                    .findFirst()
                    .orElseThrow()
                    .toLowerCase();
        }
    }

    private static String attributesOf(String setCookie) {
        return setCookie.substring(setCookie.indexOf(';'));
    }

    @Test
    @DisplayName("a default-built cookie is Secure, HttpOnly and SameSite=Lax")
    void defaultBuiltCookie() throws Exception {
        String cookie = setCookieOf("defaulted", false);

        assertThat(cookie).contains("secure").contains("httponly").contains("samesite=lax");
    }

    @Test
    @DisplayName("a cookie built with secure(false) is never Secure, whatever the flag")
    void insecureCookie() throws Exception {
        assertThat(attributesOf(setCookieOf("insecure", false))).doesNotContain("secure");
    }

    @Test
    @DisplayName("HttpOnly and SameSite are carried exactly as built")
    void attributesAsBuilt() throws Exception {
        String cookie = setCookieOf("strict", false);

        assertThat(cookie)
                .contains("samesite=strict")
                .contains("secure")
                .doesNotContain("httponly");
    }

    @Test
    @DisplayName(
            "web.secure-cookies-relaxed drops Secure from every cookie but changes nothing else")
    void relaxedDropsSecureOnly() throws Exception {
        String defaulted = setCookieOf("defaulted", true);

        assertThat(defaulted)
                .doesNotContain("secure")
                .contains("httponly")
                .contains("samesite=lax");
        stopServer();
        assertThat(setCookieOf("strict", true))
                .doesNotContain("secure")
                .contains("samesite=strict");
    }

    private Map<String, String> sessionCookieAttributes(String mode) throws Exception {
        web = KekropWeb.start(config(false));
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://localhost:"
                                                            + web.port()
                                                            + EndToEndRouteRegistrar
                                                                    .COOKIE_SESSION_PATH
                                                            + "?mode="
                                                            + mode))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            List<String> cookies = response.headers().allValues("Set-Cookie");
            assertThat(cookies).hasSize(1);
            Map<String, String> attributes = new LinkedHashMap<>();
            for (String part : cookies.getFirst().split("; ", -1)) {
                int eq = part.indexOf('=');
                attributes.put(
                        eq < 0 ? part : part.substring(0, eq),
                        eq < 0 ? "" : part.substring(eq + 1));
            }
            return attributes;
        }
    }

    @Test
    @DisplayName(
            "an issued cookie carries Path and Max-Age beside the other attributes, plus Expires")
    void issuedCookieCarriesPathAndMaxAge() throws Exception {
        Map<String, String> attributes = sessionCookieAttributes("issue");

        assertThat(attributes)
                .containsEntry("__Host-refresh_token", "tok123")
                .containsEntry("Path", "/")
                .containsEntry("Max-Age", "2592000")
                .containsEntry("HttpOnly", "")
                .containsEntry("Secure", "")
                .containsEntry("SameSite", "Strict")
                .containsKey("Expires")
                .hasSize(7);
    }

    @Test
    @DisplayName("a cleared cookie carries Path and Max-Age=0, plus Expires")
    void clearedCookieCarriesMaxAgeZero() throws Exception {
        Map<String, String> attributes = sessionCookieAttributes("clear");

        assertThat(attributes)
                .containsEntry("__Host-refresh_token", "")
                .containsEntry("Path", "/")
                .containsEntry("Max-Age", "0")
                .containsEntry("HttpOnly", "")
                .containsEntry("Secure", "")
                .containsEntry("SameSite", "Strict")
                .containsKey("Expires")
                .hasSize(7);
    }

    @Test
    @DisplayName("a cookie without path and maxAge writes neither attribute nor Expires")
    void absentPathAndMaxAgeWriteNothing() throws Exception {
        assertThat(attributesOf(setCookieOf("defaulted", false)))
                .doesNotContain("path=")
                .doesNotContain("max-age")
                .doesNotContain("expires");
    }
}
