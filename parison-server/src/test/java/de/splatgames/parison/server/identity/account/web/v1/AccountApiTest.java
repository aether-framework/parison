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
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks setup, login, CSRF protection, account administration and API tokens over real HTTP.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:accounts;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class AccountApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    @Test
    @DisplayName("a fresh server offers setup once; the first account becomes administrator")
    void setupHappensOnce() {
        final HttpTestClient browser = new HttpTestClient(this.port);
        final boolean required = browser.send("GET", "/api/v1/setup", null).tree().get("required").booleanValue();
        if (required) {
            final HttpTestClient.Answer setup = browser.send("POST", "/api/v1/setup", HttpTestClient.json(Map.of(
                    "username", "admin", "displayName", "Administrator", "password", HttpTestClient.PASSWORD)));
            assertThat(setup.status()).isEqualTo(201);
            assertThat(setup.tree().get("user").get("administrator").booleanValue()).isTrue();
            assertThat(setup.tree().get("recoveryCommand").stringValue()).endsWith(" admin reset-link admin");
        }

        assertThat(browser.send("GET", "/api/v1/setup", null).tree().get("required").booleanValue()).isFalse();
        final HttpTestClient.Answer again = browser.send("POST", "/api/v1/setup", HttpTestClient.json(Map.of(
                "username", "intruder", "displayName", "Intruder", "password", HttpTestClient.PASSWORD)));
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.detail()).isEqualTo("Parison is already set up; ask an administrator for an account");
    }

    @Test
    @DisplayName("the API needs a login, answers 401 as a problem document, and logging out ends the session")
    void loginAndLogout() {
        final HttpTestClient browser = new HttpTestClient(this.port);
        final HttpTestClient.Answer anonymous = browser.send("GET", "/api/v1/projects", null);
        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(anonymous.contentType()).isEqualTo("application/problem+json");
        assertThat(anonymous.body()).isEqualTo("{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401,"
                + "\"detail\":\"Log in first, or send a personal API token as Authorization: Bearer\","
                + "\"instance\":\"/api/v1/projects\"}");
        assertThat(browser.send("GET", "/api/v1/projects/00000000-0000-7000-8000-000000000000", null).status())
                .isEqualTo(401);
        assertThat(browser.send("GET", "/api/v1/system", null).status()).isEqualTo(200);

        browser.loginAsAdministrator();
        assertThat(browser.cookie("SESSION")).isNotNull();
        assertThat(browser.send("GET", "/api/v1/session", null).tree().get("username").stringValue())
                .isEqualTo("admin");
        assertThat(browser.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);

        assertThat(browser.send("DELETE", "/api/v1/session", null).status()).isEqualTo(204);
        assertThat(browser.send("GET", "/api/v1/projects", null).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a wrong password and an unknown user get the same answer")
    void wrongCredentials() {
        new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient browser = new HttpTestClient(this.port);
        browser.send("GET", "/api/v1/setup", null);

        final HttpTestClient.Answer wrongPassword = browser.send("POST", "/api/v1/session",
                HttpTestClient.json(Map.of("username", "admin", "password", "wrong password!")));
        final HttpTestClient.Answer unknownUser = browser.send("POST", "/api/v1/session",
                HttpTestClient.json(Map.of("username", "nobody", "password", "wrong password!")));

        assertThat(wrongPassword.status()).isEqualTo(401);
        assertThat(wrongPassword.detail())
                .isEqualTo("The username or the password is wrong, or the account is disabled")
                .isEqualTo(unknownUser.detail());
    }

    @Test
    @DisplayName("changing requests from a browser without the CSRF header are refused")
    void requiresCsrfHeader() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final String csrf = browser.cookie("XSRF-TOKEN");
        assertThat(csrf).isNotBlank();

        final HttpTestClient.Answer forged = HttpTestClient.withoutCsrf(browser).send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Forged")));

        assertThat(forged.status()).isEqualTo(403);
        assertThat(forged.detail()).startsWith("The request is not allowed; changing requests from a browser need");
    }

    @Test
    @DisplayName("only administrators manage accounts, and they cannot lock themselves out")
    void administersAccounts() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient mia = admin.createUser(this.port, "mia");

        assertThat(mia.send("GET", "/api/v1/users", null).status()).isEqualTo(403);
        assertThat(mia.send("POST", "/api/v1/users", HttpTestClient.json(Map.of("username", "evil",
                "displayName", "Evil", "password", HttpTestClient.PASSWORD))).detail())
                .isEqualTo("Only administrators manage accounts");
        assertThat(admin.send("GET", "/api/v1/users", null).tree().values().stream()
                .map(user -> user.get("username").stringValue())).contains("admin", "mia");

        final HttpTestClient.Answer invalid = admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of(
                "username", "Bad Name", "displayName", "Bad", "password", "short")));
        assertThat(invalid.status()).isEqualTo(422);
        assertThat(invalid.detail()).isEqualTo("The username \"Bad Name\" is invalid; use 3 to 32 lower-case "
                + "letters, digits, '.', '_' and '-', starting with a letter or digit");
        assertThat(admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of("username", "okname",
                "displayName", "Ok", "password", "short"))).detail())
                .isEqualTo("The password needs at least 12 characters");
        assertThat(admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of("username", "mia",
                "displayName", "Mia", "password", HttpTestClient.PASSWORD))).status()).isEqualTo(409);

        final long version = admin.send("GET", "/api/v1/session", null).tree().get("version").longValue();
        assertThat(admin.send("PATCH", "/api/v1/users/admin", HttpTestClient.json(Map.of("disabled", true,
                "version", version))).detail()).isEqualTo("You cannot revoke your own administration or disable "
                + "yourself; ask another administrator");
    }

    @Test
    @DisplayName("disabling an account ends its session and its tokens stop working")
    void disablingEndsAccess() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient leo = admin.createUser(this.port, "leo");
        final String token = leo.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().get("text").stringValue();
        assertThat(HttpTestClient.withToken(this.port, token).send("GET", "/api/v1/projects", null).status())
                .isEqualTo(200);
        final long version = admin.send("GET", "/api/v1/users", null).tree().values().stream()
                .filter(user -> user.get("username").stringValue().equals("leo")).findFirst().orElseThrow()
                .get("version").longValue();

        final HttpTestClient.Answer disabled = admin.send("PATCH", "/api/v1/users/leo",
                HttpTestClient.json(Map.of("disabled", true, "version", version)));

        assertThat(disabled.status()).as(disabled.body()).isEqualTo(200);
        assertThat(leo.send("GET", "/api/v1/projects", null).status()).isEqualTo(401);
        assertThat(HttpTestClient.withToken(this.port, token).send("GET", "/api/v1/projects", null).status())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("users change their password with the current one")
    void changesPassword() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient ida = admin.createUser(this.port, "ida");

        assertThat(ida.send("PUT", "/api/v1/me/password", HttpTestClient.json(Map.of("currentPassword", "wrong",
                "newPassword", "another long password"))).detail()).isEqualTo("The current password is wrong");
        assertThat(ida.send("PUT", "/api/v1/me/password", HttpTestClient.json(Map.of("currentPassword",
                HttpTestClient.PASSWORD, "newPassword", "another long password"))).status()).isEqualTo(204);

        final HttpTestClient fresh = new HttpTestClient(this.port);
        fresh.send("GET", "/api/v1/setup", null);
        assertThat(fresh.send("POST", "/api/v1/session", HttpTestClient.json(Map.of("username", "ida",
                "password", "another long password"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("API tokens are shown once, act without CSRF, are listed without text and can be revoked")
    void managesTokens() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient tom = admin.createUser(this.port, "tom");

        final HttpTestClient.Answer created = tom.send("POST", "/api/v1/me/tokens",
                HttpTestClient.json(Map.of("name", "Export pipeline")));
        assertThat(created.status()).isEqualTo(201);
        final String text = created.tree().get("text").stringValue();
        assertThat(text).startsWith("pat_").hasSize(47);
        final String id = created.tree().get("token").get("id").stringValue();
        assertThat(created.tree().get("token").get("prefix").stringValue()).isEqualTo(text.substring(0, 12));

        final HttpTestClient tool = HttpTestClient.withToken(this.port, text);
        assertThat(tool.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "From CI"))).status())
                .isEqualTo(201);
        final String listed = tom.send("GET", "/api/v1/me/tokens", null).body();
        assertThat(listed).contains("Export pipeline").doesNotContain(text);

        assertThat(tom.send("DELETE", "/api/v1/me/tokens/" + id, null).status()).isEqualTo(204);
        assertThat(tool.send("GET", "/api/v1/projects", null).status()).isEqualTo(401);
        assertThat(HttpTestClient.withToken(this.port, "pat_invented").send("GET", "/api/v1/projects", null)
                .status()).isEqualTo(401);
    }

    @Test
    @DisplayName("an administrator's API token cannot make tokens, people, administrators, links or settings")
    void tokensCannotAdminister() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String text = admin.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "Leaked")))
                .tree().get("text").stringValue();
        final HttpTestClient tool = HttpTestClient.withToken(this.port, text);
        assertThat(tool.send("GET", "/api/v1/people", null).status()).as("reading still works").isEqualTo(200);
        final Map<String, String> refused = new LinkedHashMap<>();
        refused.put("/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "Another")));
        refused.put("/api/v1/users", HttpTestClient.json(Map.of("username", "backdoor", "displayName", "Backdoor",
                "password", HttpTestClient.PASSWORD, "administrator", true)));
        refused.put("/api/v1/people", HttpTestClient.json(Map.of("displayName", "Backdoor Two")));
        refused.put("/api/v1/users/admin/links", HttpTestClient.json(Map.of("purpose", "RESET")));
        refused.put("/api/v1/server/sign-in/providers", HttpTestClient.json(Map.of("type", "OIDC", "key", "evil",
                "issuer", "https://evil.example", "clientId", "x")));
        for (final Map.Entry<String, String> request : refused.entrySet()) {
            final HttpTestClient.Answer answer = tool.send("POST", request.getKey(), request.getValue());
            assertThat(answer.status()).as("%s: %s", request.getKey(), answer.body()).isEqualTo(403);
            assertThat(answer.detail()).contains("API token");
        }
        assertThat(tool.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("localLogin",
                "EVERYONE"))).status()).isEqualTo(403);
        assertThat(admin.send("GET", "/api/v1/people/backdoor", null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("a reset link is never for the own account, and redeeming one revokes the account's API tokens")
    void resetLinks() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer own = admin.send("POST", "/api/v1/users/admin/links",
                HttpTestClient.json(Map.of("purpose", "RESET")));
        assertThat(own.status()).as(own.body()).isEqualTo(409);

        final HttpTestClient uma = admin.createUser(this.port, "uma");
        final String text = uma.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().get("text").stringValue();
        final HttpTestClient tool = HttpTestClient.withToken(this.port, text);
        assertThat(tool.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
        final String url = admin.send("POST", "/api/v1/users/uma/links", HttpTestClient.json(Map.of("purpose",
                "RESET"))).tree().get("url").stringValue();
        final HttpTestClient visitor = new HttpTestClient(this.port);
        visitor.send("GET", "/api/v1/setup", null);
        assertThat(visitor.send("POST", "/api/v1/links/password", HttpTestClient.json(Map.of("token",
                url.substring(url.lastIndexOf('/') + 1), "password", "a brand new long password"))).status())
                .isEqualTo(200);
        assertThat(tool.send("GET", "/api/v1/projects", null).status()).as("the token is revoked").isEqualTo(401);
    }

    @Test
    @DisplayName("an invalid bearer token is answered with 401 at once and never falls back to the session")
    void invalidTokensNeverUseTheSession() {
        final HttpTestClient browser = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient forger = HttpTestClient.withoutCsrf(browser);
        final Map<String, String> nonsense = Map.of("Authorization", "Bearer nonsense");

        final HttpTestClient.Answer forged = forger.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Forged")), nonsense);
        final HttpTestClient.Answer withCsrf = browser.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Mixed")), nonsense);
        final HttpTestClient.Answer read = browser.send("GET", "/api/v1/projects", null, nonsense);
        final HttpTestClient.Answer empty = browser.send("GET", "/api/v1/projects", null,
                Map.of("Authorization", "Bearer "));
        final HttpTestClient.Answer withoutHeader = forger.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Forged")));

        assertThat(forged.status()).as("no CSRF token and an invalid bearer: refused").isEqualTo(401);
        assertThat(forged.contentType()).isEqualTo("application/problem+json");
        assertThat(forged.detail()).isEqualTo("The API token is unknown, revoked or belongs to a disabled account; "
                + "create a new token");
        assertThat(withCsrf.status()).isEqualTo(401);
        assertThat(read.status()).isEqualTo(401);
        assertThat(empty.status()).isEqualTo(401);
        assertThat(withoutHeader.status()).as("the session still needs its CSRF token").isEqualTo(403);
        assertThat(browser.send("GET", "/api/v1/projects", null).body()).doesNotContain("Forged")
                .doesNotContain("Mixed");
    }

    @Test
    @DisplayName("a valid bearer token acts for its own user even when a session of another user is present")
    void validTokensReplaceTheSession() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient ivy = admin.createUser(this.port, "ivy");
        final String text = ivy.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "Mixed")))
                .tree().get("text").stringValue();

        final HttpTestClient.Answer me = admin.send("GET", "/api/v1/session", null, Map.of("Authorization",
                "Bearer " + text));

        assertThat(me.status()).as(me.body()).isEqualTo(200);
        assertThat(me.tree().get("username").stringValue()).isEqualTo("ivy");
        assertThat(admin.send("GET", "/api/v1/session", null).tree().get("username").stringValue())
                .as("the session is unchanged").isEqualTo("admin");
    }
}
