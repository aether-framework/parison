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

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Tests what a person does with their own account over HTTP: their sessions and email address, and what the sign-in
 * page offers on a server without email.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:own-account;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class OwnAccountApiTest {

    /**
     * A browser on Windows.
     */
    private static final String FIREFOX = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 "
            + "Firefox/140.0";

    /**
     * A browser on an iPhone.
     */
    private static final String SAFARI = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 "
            + "(KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1";

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    @Test
    @DisplayName("a person sees where they are signed in, from which browser, and ends other sessions but not this one")
    void endsOwnSessions() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "ada");
        final HttpTestClient laptop = this.signIn("ada", FIREFOX);
        final HttpTestClient phone = this.signIn("ada", SAFARI);
        final HttpTestClient tablet = this.signIn("ada", SAFARI);

        final JsonNode sessions = laptop.send("GET", "/api/v1/me/sessions", null).tree();
        assertThat(sessions.size()).isEqualTo(4);
        assertThat(sessions.get(0).get("current").booleanValue()).isTrue();
        assertThat(sessions.get(0).get("browser").stringValue()).isEqualTo("Firefox");
        assertThat(sessions.get(0).get("system").stringValue()).isEqualTo("Windows");
        assertThat(sessions.get(0).get("id").stringValue()).hasSize(16);
        assertThat(sessions.get(1).get("browser").stringValue()).isEqualTo("Safari");
        assertThat(sessions.get(1).get("system").stringValue()).isEqualTo("iOS");
        final String phoneId = phone.send("GET", "/api/v1/me/sessions", null).tree().get(0).get("id").stringValue();

        assertThat(laptop.send("DELETE", "/api/v1/me/sessions/" + sessions.get(0).get("id").stringValue(), null)
                .detail()).isEqualTo("This is the session you are using; sign out to end it");
        assertThat(laptop.send("DELETE", "/api/v1/me/sessions/" + phoneId, null).status()).isEqualTo(204);
        assertThat(phone.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
        assertThat(laptop.send("DELETE", "/api/v1/me/sessions/" + phoneId, null).status()).isEqualTo(404);
        assertThat(tablet.send("GET", "/api/v1/session", null).status()).isEqualTo(200);

        assertThat(laptop.send("DELETE", "/api/v1/me/sessions", null).tree().get("ended").intValue()).isEqualTo(2);
        assertThat(tablet.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
        assertThat(laptop.send("GET", "/api/v1/me/sessions", null).tree().size()).isEqualTo(1);
        assertThat(admin.send("GET", "/api/v1/security-events?person=ada&kind=OWN_SESSIONS_ENDED", null).tree()
                .get("events").size()).isEqualTo(2);
    }

    @Test
    @DisplayName("a person changes their email address with their password, and an address belongs to one account")
    void changesOwnEmail() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient bob = admin.createUser(this.port, "bob");
        assertThat(bob.send("PUT", "/api/v1/me/email", HttpTestClient.json(Map.of("email", "bob@example.com",
                "currentPassword", "not the password"))).detail()).isEqualTo("The current password is wrong");
        final HttpTestClient.Answer changed = bob.send("PUT", "/api/v1/me/email", HttpTestClient.json(Map.of(
                "email", " Bob@Example.COM ", "currentPassword", HttpTestClient.PASSWORD)));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.tree().get("email").stringValue()).isEqualTo("bob@example.com");
        assertThat(bob.send("GET", "/api/v1/session", null).tree().get("email").stringValue())
                .isEqualTo("bob@example.com");

        final HttpTestClient cyd = admin.createUser(this.port, "cyd");
        assertThat(cyd.send("PUT", "/api/v1/me/email", HttpTestClient.json(Map.of("email", "bob@example.com",
                "currentPassword", HttpTestClient.PASSWORD))).status()).isEqualTo(409);
        assertThat(cyd.send("PUT", "/api/v1/me/email", HttpTestClient.json(Map.of("email", "cyd@", "currentPassword",
                HttpTestClient.PASSWORD))).detail()).isEqualTo("\"cyd@\" is no email address; it looks like "
                + "name@example.com");
        assertThat(bob.send("PUT", "/api/v1/me/email", HttpTestClient.json(Map.of("email", "", "currentPassword",
                HttpTestClient.PASSWORD))).tree().get("email").isNull()).isTrue();
        assertThat(admin.send("GET", "/api/v1/security-events?person=bob&kind=EMAIL_CHANGED", null).tree()
                .get("events").get(0).get("details").get("change").stringValue()).isEqualTo("removed");
    }

    @Test
    @DisplayName("without an email server the sign-in page offers the password, and a forgotten one needs an admin")
    void signInWithoutEmail() {
        final HttpTestClient stranger = new HttpTestClient(this.port);
        final HttpTestClient.Answer options = stranger.send("GET", "/api/v1/sign-in", null);
        assertThat(options.status()).isEqualTo(200);
        assertThat(options.tree().get("resetByEmail").booleanValue()).isFalse();
        assertThat(options.tree().get("methods").get(0).get("kind").stringValue()).isEqualTo("PASSWORD");
        final HttpTestClient.Answer forgot = stranger.send("POST", "/api/v1/links/forgot", HttpTestClient.json(
                Map.of("login", "ada")));
        assertThat(forgot.status()).isEqualTo(409);
        assertThat(forgot.detail()).isEqualTo("This server sends no email; ask your server administrator for a reset "
                + "link");
    }

    /**
     * Signs a new browser in.
     *
     * @param username  the login name; the password is {@link HttpTestClient#PASSWORD}
     * @param userAgent the browser's user agent
     * @return the browser
     */
    @NotNull
    private HttpTestClient signIn(@NotNull final String username, @NotNull final String userAgent) {
        final HttpTestClient browser = new HttpTestClient(this.port);
        browser.send("GET", "/api/v1/sign-in", null);
        final HttpTestClient.Answer login = browser.send("POST", "/api/v1/session", HttpTestClient.json(Map.of(
                "username", username, "password", HttpTestClient.PASSWORD)), Map.of("User-Agent", userAgent));
        assertThat(login.status()).as(login.body()).isEqualTo(200);
        return browser;
    }
}
