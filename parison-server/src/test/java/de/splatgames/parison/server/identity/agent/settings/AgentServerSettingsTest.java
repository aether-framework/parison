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
package de.splatgames.parison.server.identity.agent.settings;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * The agent settings over REST: who may read and change them, that a bad value stores nothing, that a stored value
 * is what the server reads for agents at once, and that each change is in the security log.
 *
 * @author Erik Pförtner
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"parison.agents.expiry-cron=-", "parison.agents.registrations-per-hour=17"})
@ActiveProfiles("test")
final class AgentServerSettingsTest {

    /**
     * The settings path.
     */
    private static final String PATH = "/api/v1/server/agents/settings";

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * What the server reads for agents.
     */
    @Autowired
    private ServerSettings settings;

    /**
     * Reads rows directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * A browser signed in as the administrator.
     */
    private HttpTestClient admin;

    /**
     * Signs the administrator in.
     */
    @BeforeEach
    void signIn() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
    }

    /**
     * Puts the defaults back, so other classes sharing the database see an untouched server.
     */
    @AfterEach
    void restore() {
        final AgentSettings defaults = AgentSettings.DEFAULTS;
        final Map<String, Object> back = new HashMap<>();
        back.put("selfRegistration", defaults.dynamicRegistration());
        back.put("redirectAllowlist", defaults.redirectAllowlist());
        back.put("callsPerMinute", defaults.callsPerMinute());
        back.put("writesPerHour", defaults.writesPerHour());
        back.put("keyLifetimeDays", defaults.keyLifetime().toDays());
        back.put("unusedExpiryDays", defaults.unusedExpiry().toDays());
        assertThat(this.admin.send("PATCH", PATH, HttpTestClient.json(back)).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("shows the defaults, the configured registration limit and the address agents connect to")
    void defaults() {
        final HttpTestClient.Answer answer = this.admin.send("GET", PATH, null);
        assertThat(answer.status()).isEqualTo(200);
        final JsonNode view = answer.tree();
        assertThat(view.get("selfRegistration").booleanValue()).isTrue();
        assertThat(view.get("redirectAllowlist").size()).isEqualTo(AgentSettings.DEFAULTS.redirectAllowlist().size());
        assertThat(view.get("callsPerMinute").intValue()).isEqualTo(120);
        assertThat(view.get("keyLifetimeDays").intValue()).isEqualTo(90);
        assertThat(view.get("registrationsPerHour").intValue()).isEqualTo(17);
        assertThat(view.get("address").stringValue()).endsWith("/mcp").startsWith("http://");
    }

    @Test
    @DisplayName("stores a change the server reads for agents at once, and logs each kind of change once")
    void change() {
        final long before = events();
        final Map<String, Object> change = new HashMap<>();
        change.put("selfRegistration", false);
        change.put("redirectAllowlist", List.of(" https://claude.ai/api/mcp/auth_callback ", "",
                "https://studio.example.com/callback/*", "https://claude.ai/api/mcp/auth_callback"));
        change.put("callsPerMinute", 30);
        change.put("keyLifetimeDays", 7);
        change.put("unusedExpiryDays", 30);
        final HttpTestClient.Answer answer = this.admin.send("PATCH", PATH, HttpTestClient.json(change));
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        assertThat(answer.tree().get("redirectAllowlist").size()).isEqualTo(2);
        final AgentSettings agents = this.settings.agents();
        assertThat(agents.dynamicRegistration()).isFalse();
        assertThat(agents.redirectAllowlist()).containsExactly("https://claude.ai/api/mcp/auth_callback",
                "https://studio.example.com/callback/*");
        assertThat(agents.callsPerMinute()).isEqualTo(30);
        assertThat(agents.writesPerHour()).isEqualTo(2000);
        assertThat(agents.keyLifetime()).isEqualTo(Duration.ofDays(7));
        assertThat(agents.unusedExpiry()).isEqualTo(Duration.ofDays(30));
        assertThat(events() - before).isEqualTo(3);

        assertThat(this.admin.send("PATCH", PATH, HttpTestClient.json(change)).status()).isEqualTo(200);
        assertThat(events() - before).as("the same values again change and log nothing").isEqualTo(3);
    }

    @Test
    @DisplayName("stores nothing when one value is refused, and names it")
    void refusal() {
        final long before = events();
        for (final Map<String, Object> bad : List.of(
                Map.<String, Object>of("callsPerMinute", 10, "redirectAllowlist", List.of("https://evil.example/a*b")),
                Map.<String, Object>of("callsPerMinute", 10, "redirectAllowlist", List.of("ftp://example.com/x")),
                Map.<String, Object>of("callsPerMinute", 0),
                Map.<String, Object>of("callsPerMinute", 10, "keyLifetimeDays", 366),
                Map.<String, Object>of("callsPerMinute", 10, "unusedExpiryDays", 14),
                Map.<String, Object>of("callsPerMinute", 10, "redirectAllowlist", many(51)))) {
            final HttpTestClient.Answer answer = this.admin.send("PATCH", PATH, HttpTestClient.json(bad));
            assertThat(answer.status()).as(bad.toString()).isEqualTo(422);
            assertThat(answer.detail()).isNotBlank();
        }
        assertThat(this.settings.agents()).isEqualTo(AgentSettings.DEFAULTS);
        assertThat(events()).isEqualTo(before);
    }

    @Test
    @DisplayName("lets only administrators see and change the settings, and every person see how to connect")
    void access() {
        final HttpTestClient aiko = this.admin.createUser(this.port, "aiko-settings");
        assertThat(aiko.send("GET", PATH, null).status()).isEqualTo(403);
        assertThat(aiko.send("PATCH", PATH, HttpTestClient.json(Map.of("callsPerMinute", 1))).status())
                .isEqualTo(403);
        assertThat(this.settings.agents().callsPerMinute()).isEqualTo(120);
        assertThat(new HttpTestClient(this.port).send("GET", "/api/v1/agents/connect", null).status())
                .isEqualTo(401);
        final JsonNode connect = aiko.send("GET", "/api/v1/agents/connect", null).tree();
        assertThat(connect.get("enabled").isBoolean()).isTrue();
        assertThat(connect.get("keysAllowed").booleanValue()).isTrue();
        assertThat(connect.get("address").stringValue()).endsWith("/mcp");
    }

    /**
     * Builds an allowlist of distinct addresses.
     *
     * @param count how many
     * @return the addresses
     */
    @NotNull
    private static List<String> many(final int count) {
        return IntStream.range(0, count).mapToObj(index -> "https://studio" + index
                + ".example.com/callback").toList();
    }

    /**
     * Counts the agent setting changes in the security log.
     *
     * @return the count
     */
    private long events() {
        return this.jdbc.sql("select count(*) from security_event where kind = 'AGENTS_SWITCHED'")
                .query(Long.class).single();
    }
}
