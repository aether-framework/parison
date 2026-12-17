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

package de.splatgames.parison.server.identity.secondfactor.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks passkeys over real HTTP with a software authenticator: adding one on the account page, signing in with it
 * alone and as the second step, confirming with it, removing it, and accepting an invitation with one.
 *
 * <p>The server's public address is this test server's own, so the relying party is {@code localhost}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:passkeys;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(PasskeyApiTest.Clocks.class)
final class PasskeyApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Sets this server's own address as its public address.
     */
    @BeforeEach
    void setPublicAddress() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("publicUrl",
                this.origin()))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a passkey added on the account page signs in alone, without a username")
    void signsInWithAPasskeyAlone() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient ines = admin.createUser(this.port, "ines");
        final SoftwareAuthenticator phone = new SoftwareAuthenticator(this.origin());
        final JsonNode added = this.add(ines, phone, "Phone");
        assertThat(added.get("passkey").get("label").stringValue()).isEqualTo("Phone");
        assertThat(added.get("recoveryCodes")).as("the first second factor of a password account").hasSize(10);
        final HttpTestClient stranger = new HttpTestClient(this.port);
        assertThat(stranger.send("GET", "/api/v1/sign-in", null).body()).contains("\"PASSKEY\"");

        final JsonNode options = stranger.send("POST", "/api/v1/session/passkey/options", null).tree();
        assertThat(options.get("rpId").stringValue()).isEqualTo("localhost");
        assertThat(options.get("userVerification").stringValue()).isEqualTo("required");
        assertThat(options.path("allowCredentials").size()).isZero();
        final HttpTestClient.Answer signedIn = stranger.send("POST", "/api/v1/session/passkey",
                HttpTestClient.json(phone.get(options)));
        assertThat(signedIn.status()).as(signedIn.body()).isEqualTo(200);
        assertThat(signedIn.tree().get("username").stringValue()).isEqualTo("ines");
        assertThat(stranger.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);

        final JsonNode security = ines.send("GET", "/api/v1/me/security", null).tree();
        assertThat(security.get("passkeys").get(0).get("lastUsedAt").isNull()).isFalse();
        assertThat(ines.send("PATCH", "/api/v1/me/passkeys/" + phone.id(), HttpTestClient.json(Map.of("label",
                "Pixel"))).tree().get("label").stringValue()).isEqualTo("Pixel");

        final HttpTestClient replay = new HttpTestClient(this.port);
        replay.send("GET", "/api/v1/setup", null);
        assertThat(replay.send("POST", "/api/v1/session/passkey", HttpTestClient.json(phone.get(options))).status())
                .as("an answer needs options of its own session").isEqualTo(409);

        final HttpTestClient abandoned = new HttpTestClient(this.port);
        abandoned.send("GET", "/api/v1/setup", null);
        assertThat(abandoned.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", "ines",
                "password", HttpTestClient.PASSWORD))).status()).isEqualTo(202);
        this.clock.advance(Duration.ofMinutes(6));
        final JsonNode fresh = abandoned.send("POST", "/api/v1/session/passkey/options", null).tree();
        assertThat(fresh.path("allowCredentials").size()).as("an abandoned step is over").isZero();
        assertThat(abandoned.send("POST", "/api/v1/session/passkey", HttpTestClient.json(phone.get(fresh)))
                .status()).isEqualTo(200);
    }

    @Test
    @DisplayName("with a passkey the password asks for it as the second step, and only the person's own one counts")
    void asksForThePasskeyAfterThePassword() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient jun = admin.createUser(this.port, "jun");
        final SoftwareAuthenticator key = new SoftwareAuthenticator(this.origin());
        this.add(jun, key, "Key");
        final HttpTestClient kim = admin.createUser(this.port, "kim");
        final SoftwareAuthenticator other = new SoftwareAuthenticator(this.origin());
        this.add(kim, other, "Other");

        final HttpTestClient browser = new HttpTestClient(this.port);
        browser.send("GET", "/api/v1/setup", null);
        final HttpTestClient.Answer step = browser.send("POST", "/api/v1/session", HttpTestClient.json(Map.of(
                "username", "jun", "password", HttpTestClient.PASSWORD)));
        assertThat(step.status()).isEqualTo(202);
        assertThat(texts(step.tree().get("methods"))).containsExactly("PASSKEY", "RECOVERY_CODE");

        final JsonNode wrongOptions = browser.send("POST", "/api/v1/session/passkey/options", null).tree();
        assertThat(wrongOptions.get("allowCredentials").get(0).get("id").stringValue()).isEqualTo(key.id());
        assertThat(browser.send("POST", "/api/v1/session/passkey", HttpTestClient.json(other.get(wrongOptions)))
                .status()).isEqualTo(401);
        final JsonNode options = browser.send("POST", "/api/v1/session/passkey/options", null).tree();
        final HttpTestClient.Answer done = browser.send("POST", "/api/v1/session/passkey",
                HttpTestClient.json(key.get(options)));
        assertThat(done.status()).as(done.body()).isEqualTo(200);
        assertThat(done.tree().get("username").stringValue()).isEqualTo("jun");
        assertThat(admin.send("GET", "/api/v1/security-events?person=jun&kind=SIGN_IN_SUCCEEDED", null).body())
                .contains("password+passkey");
    }

    @Test
    @DisplayName("removing a passkey needs a recent proof, which a passkey gives; the codes go with the last factor")
    void confirmsWithAPasskey() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient lea = admin.createUser(this.port, "lea");
        final SoftwareAuthenticator key = new SoftwareAuthenticator(this.origin());
        this.add(lea, key, "Key");

        this.clock.advance(Duration.ofMinutes(11));
        assertThat(lea.send("DELETE", "/api/v1/me/passkeys/" + key.id(), null).status()).isEqualTo(403);
        final JsonNode options = lea.send("POST", "/api/v1/session/confirm/passkey/options", null).tree();
        assertThat(lea.send("POST", "/api/v1/session/confirm/passkey", HttpTestClient.json(key.get(options)))
                .status()).isEqualTo(204);
        assertThat(lea.send("DELETE", "/api/v1/me/passkeys/" + key.id(), null).status()).isEqualTo(204);

        final JsonNode security = lea.send("GET", "/api/v1/me/security", null).tree();
        assertThat(security.get("passkeys")).isEmpty();
        assertThat(security.get("recoveryCodes").get("total").intValue()).isZero();
    }

    @Test
    @DisplayName("an invitation is accepted with a passkey, which then is the only way in and cannot be removed")
    void joinsWithAPasskey() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer invited = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Mona Lind")));
        assertThat(invited.status()).as(invited.body()).isEqualTo(201);
        final String url = invited.tree().get("link").get("url").stringValue();
        final String token = url.substring(url.lastIndexOf('/') + 1);
        final SoftwareAuthenticator laptop = new SoftwareAuthenticator(this.origin());

        final HttpTestClient newcomer = new HttpTestClient(this.port);
        newcomer.send("GET", "/api/v1/sign-in", null);
        final JsonNode options = newcomer.send("POST", "/api/v1/links/passkey/options", HttpTestClient.json(Map.of(
                "token", token))).tree();
        assertThat(options.get("user").get("name").stringValue()).isEqualTo("mona.lind");
        assertThat(options.get("user").get("displayName").stringValue()).isEqualTo("Mona Lind");
        assertThat(options.get("authenticatorSelection").get("residentKey").stringValue()).isEqualTo("required");
        final HttpTestClient.Answer joined = newcomer.send("POST", "/api/v1/links/passkey", HttpTestClient.json(
                Map.of("token", token, "label", "Laptop", "credential", laptop.create(options))));
        assertThat(joined.status()).as(joined.body()).isEqualTo(200);
        assertThat(joined.tree().get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(newcomer.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
        assertThat(newcomer.send("POST", "/api/v1/links/lookup", HttpTestClient.json(Map.of("token", token)))
                .status()).as("the link is used").isEqualTo(410);

        final JsonNode security = newcomer.send("GET", "/api/v1/me/security", null).tree();
        assertThat(security.get("password").booleanValue()).isFalse();
        assertThat(security.get("recoveryCodes").get("total").intValue()).isZero();
        final HttpTestClient.Answer last = newcomer.send("DELETE", "/api/v1/me/passkeys/" + laptop.id(), null);
        assertThat(last.status()).isEqualTo(409);
        assertThat(last.detail()).startsWith("This passkey is the only way you sign in");
        assertThat(admin.send("GET", "/api/v1/people/mona.lind", null).body()).contains("\"PASSKEY\"");
    }

    @Test
    @DisplayName("a passkey-only account sets a first password after a recent proof and gets its recovery codes")
    void setsAFirstPassword() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer invited = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Paula Berg")));
        final String url = invited.tree().get("link").get("url").stringValue();
        final String token = url.substring(url.lastIndexOf('/') + 1);
        final SoftwareAuthenticator laptop = new SoftwareAuthenticator(this.origin());
        final HttpTestClient paula = new HttpTestClient(this.port);
        paula.send("GET", "/api/v1/sign-in", null);
        final JsonNode created = paula.send("POST", "/api/v1/links/passkey/options", HttpTestClient.json(Map.of(
                "token", token))).tree();
        assertThat(paula.send("POST", "/api/v1/links/passkey", HttpTestClient.json(Map.of("token", token, "label",
                "Laptop", "credential", laptop.create(created)))).status()).isEqualTo(200);

        this.clock.advance(Duration.ofMinutes(11));
        final HttpTestClient.Answer stale = paula.send("POST", "/api/v1/me/password", HttpTestClient.json(Map.of(
                "newPassword", "paula's own long secret")));
        assertThat(stale.status()).as("a password is a new way in").isEqualTo(403);
        assertThat(stale.body()).contains("urn:parison:problem:confirm-identity");
        final JsonNode options = paula.send("POST", "/api/v1/session/confirm/passkey/options", null).tree();
        assertThat(paula.send("POST", "/api/v1/session/confirm/passkey", HttpTestClient.json(laptop.get(options)))
                .status()).isEqualTo(204);
        assertThat(paula.send("POST", "/api/v1/me/password", HttpTestClient.json(Map.of("newPassword", "short")))
                .status()).isEqualTo(422);

        final HttpTestClient.Answer set = paula.send("POST", "/api/v1/me/password", HttpTestClient.json(Map.of(
                "newPassword", "paula's own long secret")));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
        assertThat(set.tree().get("recoveryCodes")).as("the passkey is now a second factor of a password").hasSize(10);
        assertThat(paula.send("GET", "/api/v1/projects", null).status()).as("the session stays").isEqualTo(200);
        assertThat(paula.send("GET", "/api/v1/me/security", null).tree().get("password").booleanValue()).isTrue();
        assertThat(paula.send("POST", "/api/v1/me/password", HttpTestClient.json(Map.of("newPassword",
                "another long secret text"))).status()).as("only a first password").isEqualTo(409);

        final HttpTestClient signIn = new HttpTestClient(this.port);
        signIn.send("GET", "/api/v1/setup", null);
        assertThat(signIn.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", "paula.berg",
                "password", "paula's own long secret"))).status()).as("the passkey is asked next").isEqualTo(202);
        final String log = admin.send("GET", "/api/v1/security-events?person=paula.berg&kind=PASSWORD_CHANGED", null)
                .body();
        assertThat(log).contains("\"first\":\"true\"");
    }

    @Test
    @DisplayName("a passkey made for another origin is refused, and nothing is stored")
    void refusesAnotherOrigin() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient nils = admin.createUser(this.port, "nils");
        final SoftwareAuthenticator phishing = new SoftwareAuthenticator("http://parison.example.net");
        final JsonNode options = nils.send("POST", "/api/v1/me/passkeys/options", null).tree();

        final HttpTestClient.Answer refused = nils.send("POST", "/api/v1/me/passkeys", HttpTestClient.json(Map.of(
                "label", "Fake", "credential", phishing.create(options))));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(nils.send("GET", "/api/v1/me/security", null).tree().get("passkeys")).isEmpty();
    }

    /**
     * Adds a passkey on the account page.
     *
     * @param browser       a browser signed in as the account
     * @param authenticator the authenticator that makes it
     * @param label         the passkey's name
     * @return the answer of the server
     */
    @NotNull
    private JsonNode add(@NotNull final HttpTestClient browser,
                         @NotNull final SoftwareAuthenticator authenticator,
                         @NotNull final String label) {
        final JsonNode options = browser.send("POST", "/api/v1/me/passkeys/options", null).tree();
        final HttpTestClient.Answer added = browser.send("POST", "/api/v1/me/passkeys", HttpTestClient.json(Map.of(
                "label", label, "credential", authenticator.create(options))));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        return added.tree();
    }

    /**
     * Returns this server's origin.
     *
     * @return the origin
     */
    @NotNull
    private String origin() {
        return "http://localhost:" + this.port;
    }

    /**
     * Returns the texts of a JSON array.
     *
     * @param array the array
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode array) {
        final List<String> texts = new ArrayList<>();
        array.values().forEach(value -> texts.add(value.stringValue()));
        return texts;
    }

    /**
     * Gives the server a clock the tests move.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Clocks {

        /**
         * Creates the configuration.
         */
        Clocks() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
