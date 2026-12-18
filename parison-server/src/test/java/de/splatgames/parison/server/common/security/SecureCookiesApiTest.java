/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.server.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks that the cookies carry {@code Secure} once the public address is {@code https}, although the requests reach
 * the server over plain HTTP, as behind a proxy that ends TLS.
 *
 * <p>The requests are sent by hand, because a browser, like the test client, does not send a {@code Secure} cookie
 * over plain HTTP.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:secure-cookies;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class SecureCookiesApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    @Test
    @DisplayName("an https public address makes the session and CSRF cookies Secure and sends HSTS")
    void marksCookiesSecure() {
        final HttpResponse<String> before = this.send("GET", "/api/v1/setup", null, null);
        final String plainCsrf = cookie(before, "XSRF-TOKEN");
        assertThat(plainCsrf).doesNotContain("Secure");
        assertThat(before.headers().firstValue("Referrer-Policy")).hasValue("same-origin");
        assertThat(before.headers().firstValue("Content-Security-Policy")).hasValueSatisfying(policy -> assertThat(
                policy).contains("script-src 'self'").contains("object-src 'none'").contains("base-uri 'none'")
                .contains("frame-ancestors 'none'").doesNotContain("unsafe-eval"));
        assertThat(this.send("GET", "/", null, null).headers().firstValue("Content-Security-Policy"))
                .as("the shell itself").isPresent();
        final String csrf = value(plainCsrf);

        assertThat(this.send("POST", "/api/v1/setup", csrf, HttpTestClient.json(Map.of("username", "erik",
                "displayName", "Erik", "password", HttpTestClient.PASSWORD, "publicUrl",
                "https://parison.example.com"))).statusCode()).isEqualTo(201);

        final HttpResponse<String> after = this.send("GET", "/api/v1/setup", null, null);
        assertThat(cookie(after, "XSRF-TOKEN")).contains("; Secure");
        assertThat(after.headers().firstValue("Strict-Transport-Security")).isPresent();

        final HttpResponse<String> login = this.send("POST", "/api/v1/session", csrf, HttpTestClient.json(Map.of(
                "username", "erik", "password", HttpTestClient.PASSWORD)));
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(cookie(login, "SESSION")).contains("; Secure").contains("; HttpOnly").contains("; SameSite=Lax");
    }

    /**
     * Sends a request by hand.
     *
     * @param method the method
     * @param path   the path
     * @param csrf   the CSRF token to send as cookie and header, or {@code null}
     * @param body   the JSON body, or {@code null}
     * @return the response
     */
    @NotNull
    private HttpResponse<String> send(@NotNull final String method,
                                      @NotNull final String path,
                                      @Nullable final String csrf,
                                      @Nullable final String body) {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
                .timeout(Patience.of(Duration.ofSeconds(10)))
                .header("Accept", "application/json, application/problem+json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (csrf != null) {
            request.header("Cookie", "XSRF-TOKEN=" + csrf).header("X-XSRF-TOKEN", csrf);
        }
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Patience.of(Duration.ofSeconds(10))).build()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the server", exception);
        }
    }

    /**
     * Returns the {@code Set-Cookie} header of a cookie.
     *
     * @param response the response
     * @param name     the cookie's name
     * @return the header value
     */
    @NotNull
    private static String cookie(@NotNull final HttpResponse<String> response, @NotNull final String name) {
        final List<String> headers = response.headers().allValues("Set-Cookie");
        return headers.stream().filter(header -> header.startsWith(name + "=")).findFirst()
                .orElseThrow(() -> new AssertionError("No cookie " + name + " in " + headers));
    }

    /**
     * Returns the value of a {@code Set-Cookie} header.
     *
     * @param header the header
     * @return the cookie's value
     */
    @NotNull
    private static String value(@NotNull final String header) {
        final int start = header.indexOf('=') + 1;
        final int end = header.indexOf(';');
        return header.substring(start, end < 0 ? header.length() : end);
    }
}
