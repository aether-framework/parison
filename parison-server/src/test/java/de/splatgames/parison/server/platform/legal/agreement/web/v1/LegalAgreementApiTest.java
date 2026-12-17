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
package de.splatgames.parison.server.platform.legal.agreement.web.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.live.parts.LiveSocket;
import de.splatgames.parison.server.content.live.service.LiveProtocol;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.legal.agreement.dto.AgreementViews;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalAgreements;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalGateState;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Starts the whole server on its own database and checks the operator's legal documents and the agreement gate over
 * real HTTP: the invariants that keep an agreement honest (never recorded for a text that was not the current one),
 * that keep the gate quiet where it has nothing to ask (no documents, API tokens), and that keep a person's
 * agreements from outliving the account.
 *
 * <p>Every test removes the documents it published, so the gate of one test never reaches the next.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:legal-agreements;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class LegalAgreementApiTest {

    /**
     * The problem type of a request the gate refused.
     */
    private static final String GATE_TYPE = "urn:parison:problem:legal-agreement-required";

    /**
     * The problem type of an agreement to a text that is not the current one.
     */
    private static final String STALE_TYPE = "urn:parison:problem:legal-stale";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads and clears the legal tables directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The gate, told after each test that the documents are gone.
     */
    @Autowired
    private LegalGateState gate;

    /**
     * The accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * The agreements, called with an account that is gone already.
     */
    @Autowired
    private LegalAgreements agreements;

    /**
     * Removes every document, version and agreement, and switches the gate for tokens off again.
     */
    @AfterEach
    void removeDocuments() {
        this.jdbc.sql("DELETE FROM legal_agreement").update();
        this.jdbc.sql("UPDATE legal_document SET current_version_id = NULL").update();
        this.jdbc.sql("DELETE FROM legal_document").update();
        this.jdbc.sql("DELETE FROM server_setting WHERE name LIKE 'legal.%'").update();
        this.gate.invalidate();
    }

    @Test
    @DisplayName("without documents the index answers, nothing is pending and the gate lets every request through")
    void noDocumentsNoGate() {
        final HttpTestClient anonymous = new HttpTestClient(this.port);
        final HttpTestClient.Answer index = anonymous.send("GET", "/api/v1/legal", null);
        assertThat(index.status()).isEqualTo(200);
        assertThat(index.tree().path("documents").size()).isZero();
        assertThat(index.tree().path("signedIn").booleanValue()).isFalse();

        final HttpTestClient anna = this.admin().createUser(this.port, "anna");
        assertThat(anna.send("GET", "/api/v1/legal/agreements/pending", null).tree().path("pending").size())
                .isZero();
        assertThat(anna.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
        assertThat(anna.send("GET", "/api/v1/legal", null).tree().path("pendingCount").intValue()).isZero();
    }

    @Test
    @DisplayName("a document without agreement, or without a current version, never gates anybody")
    void documentsThatNeedNothingNeverGate() {
        final HttpTestClient admin = this.admin();
        this.createDocument(admin, "imprint", "IMPRINT", false);
        this.draft(admin, "imprint", "1", Map.of("en", "Run by Example Ltd."));
        this.publish(admin, "imprint", "1", true, true);
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "1", Map.of("en", "Be kind."));
        this.publish(admin, "terms", "1", true, false);

        final HttpTestClient bert = admin.createUser(this.port, "bert");
        assertThat(bert.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
        assertThat(bert.send("GET", "/api/v1/legal/agreements/pending", null).tree().path("pending").size())
                .isZero();
        final HttpTestClient.Answer imprint = new HttpTestClient(this.port).send("GET",
                "/api/v1/legal/documents/imprint", null);
        assertThat(imprint.status()).isEqualTo(200);
        assertThat(imprint.tree().path("body").stringValue()).isEqualTo("Run by Example Ltd.");
    }

    @Test
    @DisplayName("an agreement with a hash that is not the current text's is refused and leaves no row")
    void staleHashIsNeverRecorded() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient carla = admin.createUser(this.port, "carla");
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "2026-12", Map.of("en", "Be kind.", "de", "Sei freundlich."));
        this.publish(admin, "terms", "2026-12", true, true);

        final HttpTestClient.Answer wrong = this.accept(carla, "terms", "2026-12", "0".repeat(64));
        assertThat(wrong.status()).isEqualTo(409);
        assertThat(wrong.tree().path("type").stringValue()).isEqualTo(STALE_TYPE);
        final HttpTestClient.Answer otherLabel = this.accept(carla, "terms", "2025-01",
                this.pendingHash(carla, "terms"));
        assertThat(otherLabel.status()).isEqualTo(409);
        assertThat(this.agreementRows("carla")).isZero();
        assertThat(carla.send("GET", "/api/v1/projects", null).status()).isEqualTo(403);

        final String german = carla.send("GET", "/api/v1/legal/agreements/pending?language=de", null).tree()
                .path("pending").get(0).path("sha256").stringValue();
        assertThat(this.accept(carla, "terms", "2026-12", german).status()).isEqualTo(200);
        final JsonNode mine = carla.send("GET", "/api/v1/legal/agreements", null).tree().path("agreements");
        assertThat(mine.size()).isEqualTo(1);
        assertThat(mine.get(0).path("language").stringValue()).isEqualTo("de");
        assertThat(mine.get(0).path("sha256").stringValue()).isEqualTo(german);
        assertThat(carla.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("several documents are accepted all or nothing")
    void acceptingIsAllOrNothing() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient dora = admin.createUser(this.port, "dora");
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "1", Map.of("en", "Be kind."));
        this.publish(admin, "terms", "1", true, true);
        this.createDocument(admin, "privacy", "PRIVACY", true);
        this.draft(admin, "privacy", "1", Map.of("en", "We keep little."));
        this.publish(admin, "privacy", "1", true, true);

        final List<Map<String, String>> versions = List.of(
                Map.of("slug", "terms", "label", "1", "sha256", this.pendingHash(dora, "terms")),
                Map.of("slug", "privacy", "label", "1", "sha256", "f".repeat(64)));
        assertThat(dora.send("POST", "/api/v1/legal/agreements", HttpTestClient.json(Map.of("versions", versions)))
                .status()).isEqualTo(409);
        assertThat(this.agreementRows("dora")).isZero();
    }

    @Test
    @DisplayName("publishing without reagree keeps agreements valid; publishing with reagree makes everyone pending")
    void reagreeDecidesWhoIsPending() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient emil = admin.createUser(this.port, "emil");
        final HttpTestClient fay = admin.createUser(this.port, "fay");
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "v1", Map.of("en", "Be kind."));
        this.publish(admin, "terms", "v1", true, true);
        assertThat(this.accept(emil, "terms", "v1", this.pendingHash(emil, "terms")).status()).isEqualTo(200);
        assertThat(this.accept(fay, "terms", "v1", this.pendingHash(fay, "terms")).status()).isEqualTo(200);

        this.draft(admin, "terms", "v2", Map.of("en", "Be kind, really."));
        this.publish(admin, "terms", "v2", false, true);
        assertThat(this.pending(emil).size()).isZero();
        assertThat(emil.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
        final JsonNode kept = this.agreed(admin, "terms");
        assertThat(kept.path("agreed").findValuesAsString("username")).contains("emil", "fay");
        assertThat(kept.path("pending").findValuesAsString("username")).doesNotContain("emil", "fay");

        this.draft(admin, "terms", "v3", Map.of("en", "New rules."));
        this.publish(admin, "terms", "v3", true, true);
        assertThat(this.pending(emil).size()).isEqualTo(1);
        assertThat(this.pending(emil).get(0).path("label").stringValue()).isEqualTo("v3");
        assertThat(this.pending(fay).size()).isEqualTo(1);
        final HttpTestClient.Answer refused = emil.send("GET", "/api/v1/projects", null);
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.tree().path("type").stringValue()).isEqualTo(GATE_TYPE);
        assertThat(refused.tree().path("pending").get(0).path("slug").stringValue()).isEqualTo("terms");
        assertThat(emil.send("GET", "/api/v1/legal", null).status()).isEqualTo(200);
        assertThat(emil.send("GET", "/api/v1/me/preferences", null).status()).isEqualTo(200);
        assertThat(emil.send("GET", "/api/v1/session", null).status()).isEqualTo(200);

        final JsonNode who = this.agreed(admin, "terms");
        assertThat(who.path("pending").findValuesAsString("username")).contains("emil", "fay");
        assertThat(who.path("agreed").findValuesAsString("username")).doesNotContain("emil", "fay");
        final HttpTestClient.Answer csv = admin.send("GET",
                "/api/v1/server/legal/documents/terms/agreements?label=v1&format=csv", null);
        assertThat(csv.status()).isEqualTo(200);
        assertThat(csv.contentType()).startsWith("text/csv");
        assertThat(csv.body()).contains("emil", "fay", "v1");

        assertThat(this.accept(emil, "terms", "v3", this.pendingHash(emil, "terms")).status()).isEqualTo(200);
        assertThat(emil.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
        assertThat(fay.send("GET", "/api/v1/projects", null).status()).isEqualTo(403);
    }

    @Test
    @DisplayName("a publish between showing the text and accepting it answers 409 and records nothing")
    void publishBetweenDisplayAndAccept() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient gina = admin.createUser(this.port, "gina");
        this.createDocument(admin, "privacy", "PRIVACY", true);
        this.draft(admin, "privacy", "1", Map.of("en", "We keep little."));
        this.publish(admin, "privacy", "1", true, true);
        final String shown = this.pendingHash(gina, "privacy");

        this.draft(admin, "privacy", "2", Map.of("en", "We keep a bit more."));
        this.publish(admin, "privacy", "2", true, true);
        final HttpTestClient.Answer late = this.accept(gina, "privacy", "1", shown);
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.tree().path("type").stringValue()).isEqualTo(STALE_TYPE);
        assertThat(late.tree().path("current").get(0).path("label").stringValue()).isEqualTo("2");
        assertThat(this.agreementRows("gina")).isZero();

        this.draft(admin, "privacy", "3", Map.of("en", "We keep a bit more."));
        this.publish(admin, "privacy", "3", false, true);
        assertThat(this.accept(gina, "privacy", "2", shown).status())
                .as("the label of a superseded version is stale even with an equal text").isEqualTo(409);
    }

    @Test
    @DisplayName("API tokens keep working while their person is pending, unless the operator switches the gate on")
    void tokensAreGatedOnlyWhenSwitchedOn() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient hana = admin.createUser(this.port, "hana");
        final String token = hana.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().path("text").stringValue();
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "1", Map.of("en", "Be kind."));
        this.publish(admin, "terms", "1", true, true);

        final HttpTestClient tool = HttpTestClient.withToken(this.port, token);
        assertThat(hana.send("GET", "/api/v1/projects", null).status()).isEqualTo(403);
        assertThat(tool.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);

        assertThat(admin.send("PATCH", "/api/v1/server/legal/settings",
                HttpTestClient.json(Map.of("gateTokens", true))).status()).isEqualTo(200);
        final HttpTestClient.Answer gated = tool.send("GET", "/api/v1/projects", null);
        assertThat(gated.status()).isEqualTo(403);
        assertThat(gated.tree().path("type").stringValue()).isEqualTo(GATE_TYPE);

        assertThat(admin.send("PATCH", "/api/v1/server/legal/settings",
                HttpTestClient.json(Map.of("gateTokens", false))).status()).isEqualTo(200);
        assertThat(tool.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("no spelling of a path reaches an endpoint around the gate")
    void otherSpellingsOfAPathAreGatedToo() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient jona = admin.createUser(this.port, "jona");
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "1", Map.of("en", "Be kind."));
        this.publish(admin, "terms", "1", true, true);

        for (final String path : List.of("/api/v1/projects", "/%61pi/v1/projects", "/api/%761/projects",
                "/api/v1/%70rojects", "/%61%70%69/v1/projects", "/api/v1/me/%74okens")) {
            final HttpTestClient.Answer refused = jona.send("GET", path, null);
            assertThat(refused.status()).as(path).isEqualTo(403);
            assertThat(refused.tree().path("type").stringValue()).as(path).isEqualTo(GATE_TYPE);
        }
        for (final String path : List.of("//api/v1/projects", "/api//v1/projects", "/api/v1/projects/",
                "/api/v1/projects;x=1", "/api;x=1/v1/projects", "/api/v1/projects.", "/api./v1/projects",
                "/API/v1/projects", "/api/v1/PROJECTS", "/api/v1/legal/../projects", "/api/v1/legal/%2e%2e/projects",
                "/api/v1/legal/..;/projects", "/api/v1/legal%2f..%2fprojects", "/api/v1/%2570rojects",
                "/x/../api/v1/projects", "/api/v1/projects%20", "/api/v1/projects%00")) {
            final HttpTestClient.Answer answer = jona.send("GET", path, null);
            assertThat(answer.status() == 200 && answer.contentType().startsWith("application/json"))
                    .as(path + " answers " + answer.status() + " " + answer.body()).isFalse();
        }
        for (final String page : List.of("/", "/index.html", "/assets/app.js", "/projects")) {
            assertThat(jona.send("GET", page, null).body()).as(page + " is no endpoint and never gated")
                    .doesNotContain(GATE_TYPE);
        }
        assertThat(jona.send("GET", "/api/v1/%6cegal/agreements/pending", null).status())
                .as("an open endpoint stays open however it is written").isEqualTo(200);
        assertThat(jona.send("DELETE", "/api/v1/%6de", null).tree().path("type").stringValue())
                .as("only reading the account is open").isEqualTo(GATE_TYPE);
    }

    @Test
    @DisplayName("an API token never agrees for its person")
    void tokensNeverAgree() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient kim = admin.createUser(this.port, "kim");
        final String token = kim.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().path("text").stringValue();
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "1", Map.of("en", "Be kind."));
        this.publish(admin, "terms", "1", true, true);

        final HttpTestClient tool = HttpTestClient.withToken(this.port, token);
        assertThat(this.accept(tool, "terms", "1", this.pendingHash(tool, "terms")).status()).isEqualTo(403);
        assertThat(this.agreementRows("kim")).isZero();
        assertThat(kim.send("GET", "/api/v1/projects", null).status()).isEqualTo(403);
        assertThat(this.accept(kim, "terms", "1", this.pendingHash(kim, "terms")).status()).isEqualTo(200);
        assertThat(kim.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("agreeing while the account is being deleted is refused as signed out and records nothing")
    void agreeingWhileTheAccountIsDeleted() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient lea = admin.createUser(this.port, "lea");
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "1", Map.of("en", "Be kind."));
        this.publish(admin, "terms", "1", true, true);
        final String shown = this.pendingHash(lea, "terms");
        // The request found the person, and the account went before the agreement was written.
        final UserEntity person = this.users.findByUsername("lea").orElseThrow();
        this.jdbc.sql("DELETE FROM app_user WHERE username = 'lea'").update();
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("lea",
                null, List.of()));
        try {
            assertThatThrownBy(() -> this.agreements.accept(person, new AgreementViews.Accept(List.of(
                    new AgreementViews.AcceptVersion("terms", "1", shown)))))
                    .isInstanceOfSatisfying(ApiException.class, refused -> assertThat(refused.status().value())
                            .isEqualTo(401));
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(this.jdbc.sql("SELECT COUNT(*) FROM legal_agreement").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("deleting an account deletes its agreements")
    void accountDeletionLeavesNoAgreement() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient ida = admin.createUser(this.port, "ida");
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "1", Map.of("en", "Be kind."));
        this.publish(admin, "terms", "1", true, true);
        assertThat(this.accept(ida, "terms", "1", this.pendingHash(ida, "terms")).status()).isEqualTo(200);
        assertThat(this.agreementRows("ida")).isEqualTo(1);
        final Object id = this.jdbc.sql("SELECT id FROM app_user WHERE username = 'ida'").query().singleValue();

        this.jdbc.sql("UPDATE app_user SET state = 'DISABLED' WHERE username = 'ida'").update();
        assertThat(admin.send("DELETE", "/api/v1/people/ida", null).status())
                .as("the pending administrator is gated outside the legal area").isEqualTo(403);
        assertThat(this.accept(admin, "terms", "1", this.pendingHash(admin, "terms")).status()).isEqualTo(200);
        assertThat(admin.send("DELETE", "/api/v1/people/ida", null).status()).isEqualTo(204);
        assertThat(this.jdbc.sql("SELECT COUNT(*) FROM legal_agreement WHERE user_id = ?").param(id).query(Long.class)
                .single()).isZero();
    }

    @Test
    @DisplayName("publishing refuses unresolved template markers, a missing fallback language and empty texts")
    void publishValidation() {
        final HttpTestClient admin = this.admin();
        this.createDocument(admin, "privacy", "PRIVACY", true);
        this.draft(admin, "privacy", "1", Map.of("de", "Verantwortlich: [[operator]]", "ja", "  "));
        final HttpTestClient.Answer refused = admin.send("POST",
                "/api/v1/server/legal/documents/privacy/versions/1/publish",
                HttpTestClient.json(Map.of("revision", this.revision(admin, "privacy", "1"), "reagree", true,
                        "makeCurrent", true)));
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.tree().path("errors").findValuesAsString("code"))
                .contains("UNRESOLVED_PLACEHOLDER", "FALLBACK_LANGUAGE_MISSING", "EMPTY_TEXT");
        assertThat(admin.send("GET", "/api/v1/legal/documents/privacy", null).status()).isEqualTo(404);

        this.draft(admin, "privacy", "1", Map.of("en", "We keep little."));
        final String seen = this.revision(admin, "privacy", "1");
        this.publish(admin, "privacy", "1", true, true);
        assertThat(admin.send("PUT", "/api/v1/server/legal/documents/privacy/versions/1",
                HttpTestClient.json(Map.of("revision", seen, "texts", List.of(Map.of("language", "en", "title", "x",
                        "body", "y")))))
                .status()).as("a published version never changes").isEqualTo(409);
        assertThat(admin.send("DELETE", "/api/v1/server/legal/documents/privacy", null).status())
                .as("a document with a published version stays").isEqualTo(409);
    }

    @Test
    @DisplayName("a live connection opened before a document was published ends, and opens again after agreeing")
    void endsOpenLiveConnections() throws Exception {
        final HttpTestClient admin = this.admin();
        final HttpTestClient lena = admin.createUser(this.port, "lena");
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "1", Map.of("en", "Be kind."));
        try (LiveSocket socket = LiveSocket.open(lena, this.port)) {
            this.publish(admin, "terms", "1", true, true);
            // Sooner than the periodic check of every 15 seconds would find it.
            assertThat(socket.awaitClose()).isEqualTo(LiveProtocol.SESSION_ENDED);
        }
        final HttpTestClient.Answer refused = lena.send("GET", "/api/v1/live/admission", null);
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.tree().path("type").stringValue()).isEqualTo(GATE_TYPE);
        assertThat(this.accept(lena, "terms", "1", this.pendingHash(lena, "terms")).status()).isEqualTo(200);
        assertThat(lena.send("GET", "/api/v1/live/admission", null).status()).isEqualTo(204);
        LiveSocket.open(lena, this.port).close();
    }

    @Test
    @DisplayName("an administrator who is pending can still manage the legal documents")
    void administratorIsNeverLockedOut() {
        final HttpTestClient admin = this.admin();
        this.createDocument(admin, "terms", "TERMS", true);
        this.draft(admin, "terms", "1", Map.of("en", "Be kind."));
        this.publish(admin, "terms", "1", true, true);
        assertThat(admin.send("GET", "/api/v1/projects", null).status()).isEqualTo(403);
        assertThat(admin.send("GET", "/api/v1/server/legal/documents", null).status()).isEqualTo(200);
        assertThat(admin.send("PATCH", "/api/v1/server/legal/documents/terms",
                HttpTestClient.json(Map.of("needsAgreement", false))).status()).isEqualTo(200);
        assertThat(admin.send("GET", "/api/v1/projects", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("the templates are listed in three languages, marked as no legal advice, with their placeholders")
    void templates() {
        final HttpTestClient admin = this.admin();
        final JsonNode catalog = admin.send("GET", "/api/v1/server/legal/templates", null).tree().path("templates");
        assertThat(catalog.findValuesAsString("id")).containsExactlyInAnyOrder("privacy", "terms", "imprint");
        for (final String id : List.of("privacy", "terms", "imprint")) {
            for (final String language : List.of("en", "de", "ja")) {
                final JsonNode template = admin.send("GET", "/api/v1/server/legal/templates/" + id + "?language="
                        + language, null).tree();
                assertThat(template.path("language").stringValue()).isEqualTo(language);
                assertThat(template.path("notLegalAdvice").booleanValue()).isTrue();
                assertThat(template.path("placeholders").size()).as(id + "." + language).isPositive();
            }
        }
        this.createDocument(admin, "privacy", "PRIVACY", true);
        final HttpTestClient.Answer fromTemplate = admin.send("POST",
                "/api/v1/server/legal/documents/privacy/versions",
                HttpTestClient.json(Map.of("label", "draft", "template", "privacy")));
        assertThat(fromTemplate.status()).isEqualTo(201);
        assertThat(fromTemplate.tree().path("texts").size()).isEqualTo(3);
    }

    @Test
    @DisplayName("the agent facts are public and follow the server settings")
    void agentFacts() {
        final JsonNode facts = new HttpTestClient(this.port).send("GET", "/api/v1/legal/agents", null).tree();
        assertThat(facts.has("agentsEnabled")).isTrue();
        assertThat(facts.path("modes").size()).isPositive();
        assertThat(facts.path("callsPerMinute").intValue()).isPositive();
        assertThat(facts.path("callLog").booleanValue()).isTrue();
    }

    /**
     * Signs in as the administrator, creating it on first use.
     *
     * @return the administrator's client
     */
    @NotNull
    private HttpTestClient admin() {
        return new HttpTestClient(this.port).loginAsAdministrator();
    }

    /**
     * Creates a document.
     *
     * @param admin          the administrator's client
     * @param slug           the document's slug
     * @param kind           its kind
     * @param needsAgreement whether people must agree to it
     */
    private void createDocument(@NotNull final HttpTestClient admin, @NotNull final String slug,
                                @NotNull final String kind, final boolean needsAgreement) {
        final HttpTestClient.Answer created = admin.send("POST", "/api/v1/server/legal/documents",
                HttpTestClient.json(Map.of("slug", slug, "kind", kind, "needsAgreement", needsAgreement,
                        "publicReading", true)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    /**
     * Creates a draft if it does not exist and sets its texts.
     *
     * @param admin  the administrator's client
     * @param slug   the document's slug
     * @param label  the version's label
     * @param bodies the body per language
     */
    private void draft(@NotNull final HttpTestClient admin, @NotNull final String slug, @NotNull final String label,
                       @NotNull final Map<String, String> bodies) {
        final String versions = "/api/v1/server/legal/documents/" + slug + "/versions";
        final HttpTestClient.Answer created = admin.send("POST", versions, HttpTestClient.json(Map.of("label",
                label)));
        assertThat(created.status()).as(created.body()).isIn(201, 409);
        final List<Map<String, String>> texts = new ArrayList<>();
        bodies.forEach((language, body) -> texts.add(Map.of("language", language, "title", slug + " " + language,
                "body", body)));
        final HttpTestClient.Answer saved = admin.send("PUT", versions + "/" + label,
                HttpTestClient.json(Map.of("revision", this.revision(admin, slug, label), "texts", texts)));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Reads the revision of a draft as it is stored.
     *
     * @param admin the administrator's client
     * @param slug  the document's slug
     * @param label the draft's label
     * @return the revision
     */
    @NotNull
    private String revision(@NotNull final HttpTestClient admin, @NotNull final String slug,
                            @NotNull final String label) {
        for (final JsonNode version : admin.send("GET", "/api/v1/server/legal/documents/" + slug, null).tree()
                .path("versions")) {
            if (label.equals(version.path("label").stringValue())) {
                return version.path("revision").stringValue();
            }
        }
        throw new AssertionError(slug + " has no version " + label);
    }

    /**
     * Publishes a draft.
     *
     * @param admin       the administrator's client
     * @param slug        the document's slug
     * @param label       the version's label
     * @param reagree     whether everyone must agree again
     * @param makeCurrent whether the version becomes the current one
     */
    private void publish(@NotNull final HttpTestClient admin, @NotNull final String slug, @NotNull final String label,
                         final boolean reagree, final boolean makeCurrent) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("revision", this.revision(admin, slug, label));
        body.put("reagree", reagree);
        body.put("makeCurrent", makeCurrent);
        final HttpTestClient.Answer published = admin.send("POST", "/api/v1/server/legal/documents/" + slug
                + "/versions/" + label + "/publish", HttpTestClient.json(body));
        assertThat(published.status()).as(published.body()).isEqualTo(200);
    }

    /**
     * Agrees to one version.
     *
     * @param person the person's client
     * @param slug   the document's slug
     * @param label  the version's label
     * @param sha256 the hash of the text shown
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer accept(@NotNull final HttpTestClient person, @NotNull final String slug,
                                         @NotNull final String label, @NotNull final String sha256) {
        return person.send("POST", "/api/v1/legal/agreements", HttpTestClient.json(Map.of("versions",
                List.of(Map.of("slug", slug, "label", label, "sha256", sha256)))));
    }

    /**
     * Returns what a person still has to agree to.
     *
     * @param person the person's client
     * @return the pending documents
     */
    @NotNull
    private JsonNode pending(@NotNull final HttpTestClient person) {
        return person.send("GET", "/api/v1/legal/agreements/pending", null).tree().path("pending");
    }

    /**
     * Returns the hash of the text a person is shown for a pending document.
     *
     * @param person the person's client
     * @param slug   the document's slug
     * @return the hash
     */
    @NotNull
    private String pendingHash(@NotNull final HttpTestClient person, @NotNull final String slug) {
        for (final JsonNode entry : this.pending(person)) {
            if (slug.equals(entry.path("slug").stringValue())) {
                return entry.path("sha256").stringValue();
            }
        }
        throw new AssertionError(slug + " is not pending");
    }

    /**
     * Returns who agreed to a document and who has not.
     *
     * @param admin the administrator's client
     * @param slug  the document's slug
     * @return the answer's tree
     */
    @NotNull
    private JsonNode agreed(@NotNull final HttpTestClient admin, @NotNull final String slug) {
        final HttpTestClient.Answer answer = admin.send("GET", "/api/v1/server/legal/documents/" + slug
                + "/agreements", null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Counts the agreement rows of a person.
     *
     * @param username the person's login name
     * @return the number of rows
     */
    private long agreementRows(@NotNull final String username) {
        return this.jdbc.sql("SELECT COUNT(*) FROM legal_agreement a JOIN app_user u ON u.id = a.user_id "
                + "WHERE u.username = ?").param(username).query(Long.class).single();
    }
}
