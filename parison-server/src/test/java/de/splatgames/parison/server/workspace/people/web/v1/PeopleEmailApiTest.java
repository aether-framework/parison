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

package de.splatgames.parison.server.workspace.people.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.platform.mail.FakeSmtpServer;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.people.service.AccessEnds;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
 * Tests the emails of the people administration over HTTP, against an SMTP server of the test: invitations, reset
 * links, the sign-in page's forgotten password, the test email and the notice of an ending membership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:people-email;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.people.access-cron=-"})
@ActiveProfiles("test")
@Import(PeopleEmailApiTest.Clocks.class)
final class PeopleEmailApiTest {

    /**
     * How long a test waits for an email.
     */
    private static final Duration WAIT = Patience.of(Duration.ofSeconds(10));

    /**
     * A one-time link in an email.
     */
    private static final Pattern LINK = Pattern.compile(
            "http://parison\\.example\\.com/(join|reset)/([A-Za-z0-9_-]+)");

    /**
     * The SMTP server of the test.
     */
    private static FakeSmtpServer smtp;

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Ends memberships and tells owners.
     */
    @Autowired
    private AccessEnds accessEnds;

    /**
     * Starts the SMTP server.
     */
    @BeforeAll
    static void startSmtp() {
        smtp = new FakeSmtpServer();
    }

    /**
     * Stops the SMTP server.
     */
    @AfterAll
    static void stopSmtp() {
        smtp.close();
    }

    /**
     * Points the server at the SMTP server, accepting, with a public address and an address for the administrator.
     */
    @BeforeEach
    void setUpEmail() {
        smtp.refuse(false);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer changed = admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(
                Map.of("publicUrl", "http://parison.example.com", "email", Map.of("host", "127.0.0.1", "port",
                        smtp.port(), "security", "NONE", "from", "parison@example.com"))));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        admin.send("PATCH", "/api/v1/users/admin", HttpTestClient.json(Map.of("email", "admin@example.com",
                "version", admin.send("GET", "/api/v1/people/admin", null).tree().get("version").longValue())));
        while (smtp.poll() != null) {
            // Forget emails an earlier test left behind.
        }
    }

    @Test
    @DisplayName("an invitation is emailed in the language asked for, with a link that opens the invitation")
    void emailsInvitations() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer added = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Ines", "email", "ines@example.com", "sendEmail", true, "language", "de")));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.tree().get("emailedTo").stringValue()).isEqualTo("ines@example.com");
        assertThat(added.tree().get("emailProblem").isNull()).isTrue();
        assertThat(added.tree().get("link").get("absolute").booleanValue()).isTrue();

        final FakeSmtpServer.Received email = smtp.next(WAIT);
        assertThat(email.recipients()).containsExactly("ines@example.com");
        assertThat(email.subject()).isEqualTo("Administrator hat dich zu Parison eingeladen");
        assertThat(email.text()).startsWith("Hallo Ines,\n\nAdministrator hat dich eingeladen, in Parison "
                + "mitzuarbeiten.");
        final Matcher link = LINK.matcher(email.text());
        assertThat(link.find()).isTrue();
        assertThat(link.group(0)).isEqualTo(added.tree().get("link").get("url").stringValue());
        final HttpTestClient newcomer = new HttpTestClient(this.port);
        newcomer.send("GET", "/api/v1/sign-in", null);
        assertThat(newcomer.send("POST", "/api/v1/links/lookup", HttpTestClient.json(Map.of("token", link.group(2))))
                .tree().get("user").get("displayName").stringValue()).isEqualTo("Ines");
    }

    @Test
    @DisplayName("a link the email server refuses is created all the same, and the answer says why it was not sent")
    void keepsLinksTheEmailServerRefuses() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        smtp.refuse(true);
        final JsonNode added = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of("displayName", "Jan",
                "email", "jan@example.com", "sendEmail", true))).tree();
        assertThat(added.get("emailedTo").isNull()).isTrue();
        assertThat(added.get("emailProblem").stringValue()).startsWith("The email server 127.0.0.1:" + smtp.port()
                + " did not take the email: ");
        assertThat(added.get("link").get("url").stringValue()).startsWith("http://parison.example.com/join/");

        final JsonNode noAddress = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of("displayName",
                "Kim", "sendEmail", true))).tree();
        assertThat(noAddress.get("emailProblem").stringValue()).isEqualTo("Kim has no email address; pass the link "
                + "on yourself");
    }

    @Test
    @DisplayName("the test email reaches the administrator, and a refusing email server answers 502")
    void sendsTestEmails() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer sent = admin.send("POST", "/api/v1/server/settings/email/test", "{}");
        assertThat(sent.status()).as(sent.body()).isEqualTo(200);
        assertThat(sent.tree().get("to").stringValue()).isEqualTo("admin@example.com");
        final FakeSmtpServer.Received email = smtp.next(WAIT);
        assertThat(email.subject()).isEqualTo("Parison can send email");
        assertThat(email.text()).startsWith("Hello Administrator,\n\nthis is the test email you asked for on "
                + "http://parison.example.com.");

        smtp.refuse(true);
        final HttpTestClient.Answer refused = admin.send("POST", "/api/v1/server/settings/email/test",
                HttpTestClient.json(Map.of("to", "someone@example.com")));
        assertThat(refused.status()).isEqualTo(502);
        assertThat(refused.detail()).contains("No such mailbox here");
        final HttpTestClient luis = admin.createUser(this.port, "luis");
        assertThat(luis.send("POST", "/api/v1/server/settings/email/test", "{}").status()).isEqualTo(403);
    }

    @Test
    @DisplayName("a forgotten password is reset by email, by login name or address, with one answer for everyone")
    void resetsForgottenPasswords() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "mona");
        admin.send("PATCH", "/api/v1/users/mona", HttpTestClient.json(Map.of("email", "mona@example.com",
                "version", admin.send("GET", "/api/v1/people/mona", null).tree().get("version").longValue())));
        admin.createUser(this.port, "nico");
        admin.send("PATCH", "/api/v1/users/nico", HttpTestClient.json(Map.of("email", "nico@example.com",
                "version", admin.send("GET", "/api/v1/people/nico", null).tree().get("version").longValue())));
        final HttpTestClient stranger = new HttpTestClient(this.port);
        final HttpTestClient.Answer optionsAnswer = stranger.send("GET", "/api/v1/sign-in", null);
        assertThat(optionsAnswer.status()).as(optionsAnswer.body()).isEqualTo(200);
        final JsonNode options = optionsAnswer.tree();
        assertThat(options.get("resetByEmail").booleanValue()).isTrue();

        assertThat(stranger.send("POST", "/api/v1/links/forgot", HttpTestClient.json(Map.of("login", "nobody")))
                .status()).isEqualTo(202);
        assertThat(stranger.send("POST", "/api/v1/links/forgot", HttpTestClient.json(Map.of("login",
                "MONA@example.com", "language", "ja"))).status()).isEqualTo(202);
        final FakeSmtpServer.Received email = smtp.next(WAIT);
        assertThat(email.recipients()).containsExactly("mona@example.com");
        assertThat(email.subject()).isEqualTo("Parison のパスワード再設定");
        final Matcher link = LINK.matcher(email.text());
        assertThat(link.find()).isTrue();
        assertThat(link.group(1)).isEqualTo("reset");
        assertThat(stranger.send("POST", "/api/v1/links/password", HttpTestClient.json(Map.of("token", link.group(2),
                "password", "mona's brand new secret"))).status()).isEqualTo(200);

        assertThat(stranger.send("POST", "/api/v1/links/forgot", HttpTestClient.json(Map.of("login", "mona")))
                .status()).as("within the cooldown").isEqualTo(202);
        assertThat(stranger.send("POST", "/api/v1/links/forgot", HttpTestClient.json(Map.of("login", "nico")))
                .status()).isEqualTo(202);
        assertThat(smtp.next(WAIT).recipients()).containsExactly("nico@example.com");
        assertThat(stranger.send("POST", "/api/v1/links/forgot", HttpTestClient.json(Map.of("login", " ")))
                .status()).isEqualTo(422);
    }

    @Test
    @DisplayName("a reset link is already known while its email is still being sent")
    void resetLinkIsKnownBeforeItsEmailLeaves() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "pia");
        admin.send("PATCH", "/api/v1/users/pia", HttpTestClient.json(Map.of("email", "pia@example.com",
                "version", admin.send("GET", "/api/v1/people/pia", null).tree().get("version").longValue())));
        final HttpTestClient stranger = new HttpTestClient(this.port);
        stranger.send("GET", "/api/v1/sign-in", null);
        smtp.hold();
        try {
            assertThat(stranger.send("POST", "/api/v1/links/forgot", HttpTestClient.json(Map.of("login", "pia")))
                    .status()).isEqualTo(202);
            final Matcher link = LINK.matcher(smtp.next(WAIT).text());
            assertThat(link.find()).isTrue();
            final HttpTestClient.Answer lookup = stranger.send("POST", "/api/v1/links/lookup",
                    HttpTestClient.json(Map.of("token", link.group(2))));
            assertThat(lookup.status()).as(lookup.body()).isEqualTo(200);
        } finally {
            smtp.release();
        }
    }

    @Test
    @DisplayName("the owners are emailed once, seven days before a membership ends")
    void tellsOwnersAboutEndingMemberships() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer created = admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of(
                "name", "Deepwater")));
        final String project = created.location().substring(created.location().indexOf("/api/v1/projects/"));
        admin.createUser(this.port, "otto");
        admin.send("PUT", project + "/members/otto", HttpTestClient.json(Map.of("role", "VIEWER")));
        final LocalDate until = LocalDate.ofInstant(this.clock.instant(), ZoneOffset.UTC).plusDays(10);
        admin.send("PUT", project + "/members/otto/access", HttpTestClient.json(Map.of("until", until.toString())));

        this.accessEnds.run();
        assertThat(smtp.poll()).as("ten days before, nobody is told").isNull();
        this.clock.advance(Duration.ofDays(3));
        this.accessEnds.run();
        final FakeSmtpServer.Received email = smtp.next(WAIT);
        assertThat(email.recipients()).containsExactly("admin@example.com");
        assertThat(email.subject()).startsWith("otto's access to Deepwater ends on ");
        assertThat(email.text()).contains("http://parison.example.com/projects/");
        this.accessEnds.run();
        assertThat(smtp.poll()).as("told once").isNull();
    }

    /**
     * Runs the server on a {@link SettableClock}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration(proxyBeanMethods = false)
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
