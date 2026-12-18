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

package de.splatgames.parison.server.identity.account.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks the setup of a fresh server: it asks for the public address, names the recovery command, and two setups at
 * the same time create one administrator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:setup-race;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class SetupApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    @Test
    @DisplayName("a bad public address leaves the server unset; two setups at once create one administrator")
    void setsUpOnce() throws Exception {
        final HttpTestClient first = new HttpTestClient(this.port);
        first.send("GET", "/api/v1/setup", null);
        final HttpTestClient.Answer invalid = first.send("POST", "/api/v1/setup", HttpTestClient.json(Map.of(
                "username", "erik", "displayName", "Erik", "password", HttpTestClient.PASSWORD,
                "publicUrl", "parison.example.com")));
        assertThat(invalid.status()).isEqualTo(422);
        assertThat(first.send("GET", "/api/v1/setup", null).tree().get("required").booleanValue()).isTrue();

        final HttpTestClient second = new HttpTestClient(this.port);
        second.send("GET", "/api/v1/setup", null);
        final CountDownLatch start = new CountDownLatch(1);
        final List<HttpTestClient.Answer> answers;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            final Future<HttpTestClient.Answer> one = pool.submit(() -> {
                start.await(Patience.seconds(10), TimeUnit.SECONDS);
                return first.send("POST", "/api/v1/setup", setup("erik", "http://Parison.Example.com:8080/"));
            });
            final Future<HttpTestClient.Answer> two = pool.submit(() -> {
                start.await(Patience.seconds(10), TimeUnit.SECONDS);
                return second.send("POST", "/api/v1/setup", setup("mallory", "http://evil.example"));
            });
            start.countDown();
            answers = List.of(one.get(Patience.seconds(20), TimeUnit.SECONDS),
                    two.get(Patience.seconds(20), TimeUnit.SECONDS));
        }

        assertThat(answers.stream().map(HttpTestClient.Answer::status)).containsExactlyInAnyOrder(201, 409);
        final HttpTestClient.Answer created = answers.stream().filter(answer -> answer.status() == 201).findFirst()
                .orElseThrow();
        final JsonNode result = created.tree();
        final String username = result.get("user").get("username").stringValue();
        assertThat(result.get("user").get("administrator").booleanValue()).isTrue();
        assertThat(result.get("user").get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(result.get("recoveryCommand").stringValue()).startsWith("java -jar ")
                .endsWith(" admin reset-link " + username);

        final HttpTestClient admin = new HttpTestClient(this.port).login(username);
        assertThat(admin.send("GET", "/api/v1/users", null).tree().size()).isEqualTo(1);
        assertThat(admin.send("GET", "/api/v1/server/settings", null).tree().get("publicUrl").stringValue())
                .isEqualTo(username.equals("erik") ? "http://parison.example.com:8080" : "http://evil.example");
        assertThat(admin.send("GET", "/api/v1/security-events?kind=SETUP_COMPLETED", null).tree().get("events")
                .get(0).get("subject").get("username").stringValue()).isEqualTo(username);
    }

    /**
     * Writes the body of a setup.
     *
     * @param username  the administrator's username
     * @param publicUrl the public address
     * @return the JSON text
     */
    @NotNull
    private static String setup(@NotNull final String username, @NotNull final String publicUrl) {
        return HttpTestClient.json(Map.of("username", username, "displayName", username, "password",
                HttpTestClient.PASSWORD, "publicUrl", publicUrl));
    }
}
