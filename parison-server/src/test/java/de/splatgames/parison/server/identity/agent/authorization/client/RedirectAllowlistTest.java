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

package de.splatgames.parison.server.identity.agent.authorization.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks which addresses a self-registering client may return to: the exact entries, the entries ending in
 * {@code /*}, loopback on any port, and the tricks that make an address look like an allowed one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RedirectAllowlistTest {

    /**
     * The installation's default list.
     */
    @NotNull
    private static final RedirectAllowlist DEFAULTS = new RedirectAllowlist(
            AgentSettings.DEFAULTS.redirectAllowlist());

    @ParameterizedTest
    @ValueSource(strings = {
        "https://claude.ai/api/mcp/auth_callback",
        "https://chatgpt.com/connector_platform_oauth_redirect",
        "https://www.cursor.com/agents/mcp/oauth/callback",
        "http://localhost:8787/callback",
        "http://localhost/callback",
        "http://127.0.0.1:53111/callback",
        "http://127.0.0.1:1/",
        "http://localhost:65535/oauth/callback?client=vscode",
        "https://CLAUDE.AI/api/mcp/auth_callback"})
    @DisplayName("admits the default clients' callbacks and loopback on any port")
    void admitsDefaults(@NotNull final String uri) {
        assertThat(DEFAULTS.admits(uri)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "https://claude.ai/api/mcp/auth_callback/",
        "https://claude.ai/api/mcp/auth_callback2",
        "https://claude.ai/api/mcp/auth_callback?next=https://evil.example.com",
        "https://claude.ai/api/mcp/auth_callback#x",
        "https://claude.ai/api/mcp/../mcp/auth_callback",
        "https://claude.ai/api/mcp/%2e%2e/mcp/auth_callback",
        "https://claude.ai:8443/api/mcp/auth_callback",
        "https://claude.ai@evil.example.com/api/mcp/auth_callback",
        "https://evil.example.com@claude.ai/api/mcp/auth_callback",
        "https://claude.ai.evil.example.com/api/mcp/auth_callback",
        "https://evil.example.com/api/mcp/auth_callback",
        "http://claude.ai/api/mcp/auth_callback",
        "ftp://claude.ai/api/mcp/auth_callback",
        "//claude.ai/api/mcp/auth_callback",
        "/api/mcp/auth_callback",
        "claude.ai/api/mcp/auth_callback",
        "https:\\\\claude.ai/api/mcp/auth_callback",
        "https://claude.ai\\@evil.example.com/api/mcp/auth_callback",
        "http://localhost.evil.example.com/callback",
        "http://127.0.0.1.nip.io/callback",
        "https://localhost/callback",
        "http://localhost@evil.example.com/callback",
        "http://user:pass@localhost:8787/callback",
        "http://localhost:8787/callback#frag",
        "http://localhost:8787/a/../callback",
        "http://192.168.1.20:8787/callback",
        "http://0.0.0.0:8787/callback",
        "http://[::1]:8787/callback",
        "javascript:alert(1)",
        "data:text/html,hello",
        "",
        " https://claude.ai/api/mcp/auth_callback",
        "https://claude.ai/api/mcp/auth_callback\n",
        "https://claude.ai/api/mcp/auth%5Fcallback"})
    @DisplayName("refuses addresses that only look like allowed ones")
    void refusesLookalikes(@NotNull final String uri) {
        assertThat(DEFAULTS.admits(uri)).isFalse();
    }

    @Test
    @DisplayName("an entry ending in /* admits its paths and nothing above or beside them")
    void prefixEntries() {
        final RedirectAllowlist list = new RedirectAllowlist(List.of("https://agents.example.com/oauth/*"));

        assertThat(list.admits("https://agents.example.com/oauth/back")).isTrue();
        assertThat(list.admits("https://agents.example.com/oauth/deep/back?x=1")).isTrue();
        assertThat(list.admits("https://agents.example.com/oauth/")).isTrue();
        assertThat(list.admits("https://agents.example.com/oauth")).isFalse();
        assertThat(list.admits("https://agents.example.com/oauthx/back")).isFalse();
        assertThat(list.admits("https://agents.example.com/oauth/../admin")).isFalse();
        assertThat(list.admits("https://agents.example.com/oauth/%2e%2e/admin")).isFalse();
        assertThat(list.admits("https://agents.example.com:444/oauth/back")).isFalse();
        assertThat(list.admits("http://agents.example.com/oauth/back")).isFalse();
        assertThat(list.admits("https://sub.agents.example.com/oauth/back")).isFalse();
    }

    @Test
    @DisplayName("an exact entry with a port admits that port only, also on loopback")
    void portsInEntries() {
        final RedirectAllowlist list = new RedirectAllowlist(List.of("http://localhost:8787/callback",
                "https://agents.example.com:8443/cb"));

        assertThat(list.admits("http://localhost:8787/callback")).isTrue();
        assertThat(list.admits("http://localhost:8788/callback")).isFalse();
        assertThat(list.admits("https://agents.example.com:8443/cb")).isTrue();
        assertThat(list.admits("https://agents.example.com/cb")).isFalse();
    }

    @Test
    @DisplayName("tells whether every address of a client returns only to this machine")
    void loopback() {
        assertThat(RedirectAllowlist.isLoopback("http://127.0.0.1:53111/callback")).isTrue();
        assertThat(RedirectAllowlist.isLoopback("http://localhost:8787/callback")).isTrue();
        assertThat(RedirectAllowlist.isLoopback("http://[::1]:8787/callback")).isTrue();
        assertThat(RedirectAllowlist.isLoopback("https://localhost:8787/callback")).isFalse();
        assertThat(RedirectAllowlist.isLoopback("http://[::2]:8787/callback")).isFalse();
        assertThat(RedirectAllowlist.isLoopback("https://www.cursor.com/agents/mcp/oauth/callback")).isFalse();
        assertThat(RedirectAllowlist.isLoopback("http://localhost.evil.example.com/cb")).isFalse();
        assertThat(RedirectAllowlist.isLoopback("not an address")).isFalse();
    }

    @Test
    @DisplayName("refuses a list entry that is no address and admits nothing with an empty list")
    void entries() {
        assertThatThrownBy(() -> new RedirectAllowlist(List.of("claude.ai/callback")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RedirectAllowlist(List.of("https://*.example.com/cb")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new RedirectAllowlist(List.of()).admits("https://claude.ai/api/mcp/auth_callback")).isFalse();
    }

    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("an admitted random address is always an allowed host with the allowed path, or loopback over http")
    void randomAddresses(final long seed) {
        final Random random = new Random(seed);
        final String[] schemes = {"https", "http", "HTTPS", "ftp", "javascript", ""};
        final String[] users = {"", "claude.ai@", "user:pw@", "evil.example.com@"};
        final String[] hosts = {"claude.ai", "CLAUDE.AI", "claude.ai.evil.example.com", "evil.example.com",
            "chatgpt.com", "www.cursor.com", "cursor.com", "localhost", "127.0.0.1", "127.0.0.2", "[::1]",
            "localhost.evil.example.com", "0.0.0.0", "claude.ai%2eevil.example.com", "claude.ai\\"};
        final String[] ports = {"", ":443", ":80", ":8787", ":65535", ":0", ":-1", ":x"};
        final String[] paths = {"/api/mcp/auth_callback", "/connector_platform_oauth_redirect",
            "/agents/mcp/oauth/callback", "/callback", "/", "", "/api/mcp/../mcp/auth_callback",
            "/api/mcp/%2e%2e/auth_callback", "/api/mcp/auth_callback/", "//evil.example.com/x", "/a\\b"};
        final String[] tails = {"", "", "?x=1", "#f", "?a=b#c", " ", "\t"};
        for (int round = 0; round < 2000; round++) {
            final String scheme = schemes[random.nextInt(schemes.length)];
            final String host = hosts[random.nextInt(hosts.length)];
            final String port = ports[random.nextInt(ports.length)];
            final String path = paths[random.nextInt(paths.length)];
            final String uri = (scheme.isEmpty() ? "" : scheme + "://") + users[random.nextInt(users.length)] + host
                    + port + path + tails[random.nextInt(tails.length)];
            if (!DEFAULTS.admits(uri)) {
                continue;
            }
            final String lower = uri.toLowerCase(Locale.ROOT);
            final boolean hosted = lower.equals("https://claude.ai/api/mcp/auth_callback")
                    || lower.equals("https://chatgpt.com/connector_platform_oauth_redirect")
                    || lower.equals("https://www.cursor.com/agents/mcp/oauth/callback");
            final boolean loopback = (lower.startsWith("http://localhost") || lower.startsWith("http://127.0.0.1"))
                    && !lower.contains("@") && !lower.contains("#") && !lower.contains("..")
                    && !lower.contains("%2e") && !lower.contains("\\") && !lower.contains(" ")
                    && !lower.contains("\t") && !lower.startsWith("http://localhost.")
                    && !lower.startsWith("http://127.0.0.1.");
            assertThat(hosted || loopback).as("seed %d admitted %s", seed, uri).isTrue();
        }
    }

    /**
     * Returns the seeds of the random addresses.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13, 21, 34);
    }
}
