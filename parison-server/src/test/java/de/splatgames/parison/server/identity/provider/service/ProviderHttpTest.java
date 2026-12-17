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

package de.splatgames.parison.server.identity.provider.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks which addresses Parison may ask for sign-in providers, and that answers are bounded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProviderHttpTest {

    @Test
    @DisplayName("link-local and this machine are refused by default; private ranges only when turned off")
    void addresses() throws IOException {
        final ProviderHttp standard = new ProviderHttp(true, false);
        assertThat(standard.allowed(ip("169.254.169.254"))).as("cloud metadata").isFalse();
        assertThat(standard.allowed(ip("fe80::1"))).isFalse();
        assertThat(standard.allowed(ip("0.0.0.0"))).isFalse();
        assertThat(standard.allowed(ip("127.0.0.1"))).isFalse();
        assertThat(standard.allowed(ip("::1"))).isFalse();
        assertThat(standard.allowed(ip("10.1.2.3"))).as("a Keycloak on the LAN").isTrue();
        assertThat(standard.allowed(ip("fd00::5"))).isTrue();
        assertThat(standard.allowed(ip("203.0.113.7"))).isTrue();

        final ProviderHttp strict = new ProviderHttp(false, false);
        assertThat(strict.allowed(ip("10.1.2.3"))).isFalse();
        assertThat(strict.allowed(ip("192.168.0.9"))).isFalse();
        assertThat(strict.allowed(ip("fd00::5"))).isFalse();
        assertThat(strict.allowed(ip("100.64.0.1"))).isFalse();
        assertThat(strict.allowed(ip("203.0.113.7"))).isTrue();

        assertThatThrownBy(() -> standard.json(URI.create("http://127.0.0.1:1/x"), null))
                .isInstanceOf(ProviderHttp.ProviderHttpException.class).hasMessageContaining("may not ask");
    }

    @Test
    @DisplayName("an answer larger than a mebibyte is refused")
    void boundsAnswers() throws IOException {
        final HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/big", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                final byte[] chunk = "{\"a\":\"".getBytes(StandardCharsets.UTF_8);
                out.write(chunk);
                final byte[] filler = new byte[64 * 1024];
                Arrays.fill(filler, (byte) 'x');
                for (int written = 0; written < ProviderHttp.MAX_BYTES * 2; written += filler.length) {
                    out.write(filler);
                }
            } catch (final IOException ignored) {
                // The client stops reading once it has seen too much.
            }
        });
        server.createContext("/small", exchange -> {
            final byte[] body = "{\"issuer\":\"x\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            final ProviderHttp http = new ProviderHttp(true, true);
            final String base = "http://127.0.0.1:" + server.getAddress().getPort();
            assertThat(http.json(URI.create(base + "/small"), null)).isPresent();
            assertThatThrownBy(() -> http.json(URI.create(base + "/big"), null))
                    .isInstanceOf(ProviderHttp.ProviderHttpException.class).hasMessageContaining("too much");
        } finally {
            server.stop(0);
        }
    }

    /**
     * Parses an address literal.
     *
     * @param literal the address, such as {@code 10.1.2.3}
     * @return the address
     * @throws IOException if it is no address
     */
    @NotNull
    private static InetAddress ip(@NotNull final String literal) throws IOException {
        return InetAddress.getAllByName(literal)[0];
    }
}
