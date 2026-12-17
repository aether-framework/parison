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
package de.splatgames.parison.server.platform.legal.document.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalGateState;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks writing, publishing and reading the operator's legal documents over real HTTP: two operators never overwrite
 * or publish each other's text unseen, nothing is readable before it was current, every label has an address, the
 * changes that bind people ask who it is and are logged, and no text breaks the database or the page that shows it.
 *
 * <p>The server runs on a {@link SettableClock}, so an old sign-in needs no sleeping. Every test removes its documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:legal-documents;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(LegalDocumentApiTest.Clocks.class)
final class LegalDocumentApiTest {

    /**
     * The address of the documents.
     */
    private static final String DOCUMENTS = "/api/v1/server/legal/documents";

    /**
     * The problem type of a change to a draft somebody else changed.
     */
    private static final String DRAFT_STALE = "urn:parison:problem:legal-draft-stale";

    /**
     * The problem type of a sensitive change without a recent proof.
     */
    private static final String CONFIRM_IDENTITY = "urn:parison:problem:confirm-identity";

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
     * Removes every document and agreement and the settings of the legal area.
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
    @DisplayName("of two saves from the same text the second is refused, answers the stored text and changes nothing")
    void twoOperatorsNeverOverwriteEachOther() {
        final HttpTestClient anna = this.admin();
        final HttpTestClient ben = this.admin();
        this.document(anna, "privacy", true);
        final JsonNode opened = this.draft(anna, "privacy", "1");
        final String base = revision(opened);

        final HttpTestClient.Answer first = save(anna, "privacy", "1", base, Map.of("en", "Anna's English.", "de",
                "Annas Deutsch."));
        assertThat(first.status()).as(first.body()).isEqualTo(200);
        assertThat(revision(first.tree())).isNotEqualTo(base);

        final HttpTestClient.Answer second = save(ben, "privacy", "1", base, Map.of("en", "Ben's English."));
        assertThat(second.status()).as(second.body()).isEqualTo(409);
        assertThat(second.tree().path("type").stringValue()).isEqualTo(DRAFT_STALE);
        final JsonNode current = second.tree().path("current");
        assertThat(revision(current)).isEqualTo(revision(first.tree()));
        assertThat(current.path("texts").findValuesAsString("body")).containsExactlyInAnyOrder("Anna's English.",
                "Annas Deutsch.");
        assertThat(this.bodies(anna, "privacy", "1")).containsExactlyInAnyOrder("Anna's English.", "Annas Deutsch.");

        assertThat(save(ben, "privacy", "1", revision(current), Map.of("en", "Both.")).status()).isEqualTo(200);
        assertThat(this.bodies(anna, "privacy", "1")).containsExactly("Both.");
    }

    @Test
    @DisplayName("publishing and deleting name the text they saw, and are refused when it is another one")
    void publishesOnlyWhatWasSeen() {
        final HttpTestClient anna = this.admin();
        final HttpTestClient ben = this.admin();
        this.document(anna, "privacy", true);
        this.draft(anna, "privacy", "1");
        final String seen = revision(save(anna, "privacy", "1", this.revisionOf(anna, "privacy", "1"),
                Map.of("en", "What Anna read.")).tree());
        final HttpTestClient.Answer changed = save(ben, "privacy", "1", seen, Map.of("en", "What Ben wrote."));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);

        final HttpTestClient.Answer unseen = publish(anna, "privacy", "1", seen, true, true, null);
        assertThat(unseen.status()).as(unseen.body()).isEqualTo(409);
        assertThat(unseen.tree().path("type").stringValue()).isEqualTo(DRAFT_STALE);
        assertThat(unseen.tree().path("current").path("texts").get(0).path("body").stringValue())
                .isEqualTo("What Ben wrote.");
        assertThat(new HttpTestClient(this.port).send("GET", "/api/v1/legal/documents/privacy", null).status())
                .isEqualTo(404);
        assertThat(delete(anna, "privacy", "1", seen).status()).isEqualTo(409);
        assertThat(this.bodies(anna, "privacy", "1")).containsExactly("What Ben wrote.");

        assertThat(publish(anna, "privacy", "1", revision(changed.tree()), true, true, null).status())
                .isEqualTo(200);
    }

    @Test
    @DisplayName("a save, a deletion or a publication that names no text is refused")
    void theRevisionIsRequired() {
        final HttpTestClient admin = this.admin();
        this.document(admin, "privacy", true);
        this.draft(admin, "privacy", "1");
        assertThat(save(admin, "privacy", "1", null, Map.of("en", "Text.")).status()).isEqualTo(422);
        assertThat(publish(admin, "privacy", "1", null, true, true, null).status()).isEqualTo(422);
        assertThat(admin.send("DELETE", DOCUMENTS + "/privacy/versions/1", null).status()).isEqualTo(422);
        assertThat(this.version(admin, "privacy", "1").path("state").stringValue()).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("a draft deleted and created anew under its label is another draft to whoever saw the old one")
    void aRecreatedDraftIsAnotherDraft() {
        final HttpTestClient anna = this.admin();
        final HttpTestClient ben = this.admin();
        this.document(anna, "privacy", true);
        final String old = revision(this.draft(anna, "privacy", "1"));
        assertThat(delete(ben, "privacy", "1", old).status()).isEqualTo(204);
        this.draft(ben, "privacy", "1");
        assertThat(save(anna, "privacy", "1", old, Map.of("en", "Late.")).status()).isEqualTo(409);
    }

    @Test
    @DisplayName("a version that was never current is readable by nobody; one that was current stays readable")
    void onlyWhatWasCurrentIsReadable() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient reader = admin.createUser(this.port, "reader");
        final HttpTestClient visitor = new HttpTestClient(this.port);
        this.document(admin, "terms", false);
        this.published(admin, "terms", "1", "First.", true, true);
        this.published(admin, "terms", "2", "Not yet.", true, false);

        for (final HttpTestClient who : List.of(visitor, reader)) {
            assertThat(who.send("GET", "/api/v1/legal/documents/terms/versions/2", null).status()).isEqualTo(404);
            assertThat(who.send("GET", "/api/v1/legal/documents/terms", null).tree().path("body").stringValue())
                    .isEqualTo("First.");
        }
        assertThat(admin.send("POST", DOCUMENTS + "/terms/versions/2/current", null).status()).isEqualTo(200);
        assertThat(visitor.send("GET", "/api/v1/legal/documents/terms", null).tree().path("body").stringValue())
                .isEqualTo("Not yet.");
        assertThat(visitor.send("GET", "/api/v1/legal/documents/terms/versions/1", null).status())
                .as("what was current stays readable").isEqualTo(200);
    }

    @Test
    @DisplayName("without asking again a version joins the current version's round, not the highest one published")
    void withoutReagreeTheRoundIsTheCurrentVersions() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient vera = admin.createUser(this.port, "vera");
        this.document(admin, "terms", true);
        this.published(admin, "terms", "1", "First.", true, true);
        this.accept(vera, "terms", "1");
        this.accept(admin, "terms", "1");
        this.published(admin, "terms", "2", "Prepared, asks everyone again.", true, false);
        this.published(admin, "terms", "3", "First, without a typing error.", false, true);

        assertThat(vera.send("GET", "/api/v1/legal/agreements/pending", null).tree().path("pending").size())
                .as("nobody is asked again").isZero();
        assertThat(admin.send("POST", DOCUMENTS + "/terms/versions/2/current", null).status()).isEqualTo(200);
        assertThat(vera.send("GET", "/api/v1/legal/agreements/pending", null).tree().path("pending").size())
                .as("the prepared version still asks").isEqualTo(1);
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {".", "..", "1;2", "a/b", "a\\b", "a?b", "a#b", "a%b", "a\nb", "a:b", "a\u0000", "-", " ",
            "current", "a\"b", "a" + (char) 0x202E + "b"})
    @DisplayName("a label that has no address of its own is refused")
    void labelsWithoutAnAddressAreRefused(@NotNull final String label) {
        final HttpTestClient admin = this.admin();
        this.document(admin, "terms", false);
        assertThat(admin.send("POST", DOCUMENTS + "/terms/versions", HttpTestClient.json(Map.of("label", label)))
                .status()).isEqualTo(422);
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"2026-12", "3.1", "v4", "3 (Dez. 2026), neu+1", "März 2026", "第2版", "a_b", "1..2", "v1."})
    @DisplayName("every label that is accepted can be saved, published, read and made current")
    void everyAcceptedLabelWorks(@NotNull final String label) {
        final HttpTestClient admin = this.admin();
        this.document(admin, "terms", false);
        this.published(admin, "terms", label, "Text.", true, true);
        final HttpTestClient.Answer read = new HttpTestClient(this.port).send("GET",
                "/api/v1/legal/documents/terms/versions/" + encoded(label), null);
        assertThat(read.status()).isEqualTo(200);
        assertThat(read.tree().path("label").stringValue()).isEqualTo(label);
        assertThat(admin.send("POST", DOCUMENTS + "/terms/versions/" + encoded(label) + "/current", null).status())
                .isEqualTo(200);
    }

    @Test
    @DisplayName("a document is deleted only with exactly the drafts its administrator saw")
    void aDocumentGoesOnlyWithItsSeenDrafts() {
        final HttpTestClient anna = this.admin();
        final HttpTestClient ben = this.admin();
        this.document(anna, "privacy", true);
        final String seen = revision(this.draft(anna, "privacy", "1"));
        final String written = revision(save(ben, "privacy", "1", seen, Map.of("en", "Ten pages.")).tree());

        for (final List<String> stale : List.of(List.<String>of(), List.of(seen), List.of(written, seen))) {
            final HttpTestClient.Answer refused = deleteDocument(anna, "privacy", stale);
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.tree().path("type").stringValue()).isEqualTo(DRAFT_STALE);
            assertThat(refused.tree().path("currentDocument").path("versions").get(0).path("texts").get(0)
                    .path("body").stringValue()).isEqualTo("Ten pages.");
        }
        final String second = revision(this.draft(ben, "privacy", "2"));
        assertThat(deleteDocument(anna, "privacy", List.of(written)).status()).as("a draft never seen").isEqualTo(409);
        assertThat(deleteDocument(anna, "privacy", List.of(second, written)).status()).isEqualTo(204);
        assertThat(anna.send("GET", DOCUMENTS + "/privacy", null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("every change that binds people asks who it is after a while, and does nothing before")
    void bindingChangesNeedAFreshProof() {
        final HttpTestClient admin = this.admin();
        this.document(admin, "terms", false);
        this.document(admin, "imprint", false);
        this.published(admin, "terms", "1", "First.", true, true);
        this.published(admin, "terms", "2", "Second.", true, false);
        final String draft = revision(save(admin, "terms", "3", revision(this.draft(admin, "terms", "3")),
                Map.of("en", "Third.")).tree());
        this.clock.advance(Duration.ofMinutes(11));

        final Map<String, HttpTestClient.Answer> refused = new LinkedHashMap<>();
        refused.put("publish", publish(admin, "terms", "3", draft, true, true, null));
        refused.put("make current", admin.send("POST", DOCUMENTS + "/terms/versions/2/current", null));
        refused.put("delete draft", delete(admin, "terms", "3", draft));
        refused.put("delete document", admin.send("DELETE", DOCUMENTS + "/imprint", null));
        refused.put("agreement on", admin.send("PATCH", DOCUMENTS + "/terms",
                HttpTestClient.json(Map.of("needsAgreement", true))));
        refused.put("settings", admin.send("PATCH", "/api/v1/server/legal/settings",
                HttpTestClient.json(Map.of("gateTokens", true))));
        refused.forEach((what, answer) -> {
            assertThat(answer.status()).as(what).isEqualTo(403);
            assertThat(answer.tree().path("type").stringValue()).as(what).isEqualTo(CONFIRM_IDENTITY);
        });
        final JsonNode terms = admin.send("GET", DOCUMENTS + "/terms", null).tree();
        assertThat(terms.path("currentLabel").stringValue()).isEqualTo("1");
        assertThat(terms.path("needsAgreement").booleanValue()).isFalse();
        assertThat(terms.path("versions").size()).isEqualTo(3);
        assertThat(save(admin, "terms", "3", draft, Map.of("en", "Writing on needs no proof.")).status())
                .isEqualTo(200);

        assertThat(admin.send("POST", "/api/v1/session/confirm", HttpTestClient.json(Map.of("password",
                HttpTestClient.PASSWORD))).status()).isEqualTo(204);
        assertThat(admin.send("POST", DOCUMENTS + "/terms/versions/2/current", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("deleting a draft and changing the settings of the legal area are in the security log")
    void deletionsAndSettingsAreLogged() {
        final HttpTestClient admin = this.admin();
        this.document(admin, "terms", false);
        delete(admin, "terms", "spoiled", revision(this.draft(admin, "terms", "spoiled")));
        assertThat(this.log(admin, "LEGAL_DOCUMENT_CHANGED")).contains("DRAFT_DELETED", "spoiled");

        assertThat(admin.send("PATCH", "/api/v1/server/legal/settings", HttpTestClient.json(Map.of("gateTokens",
                true, "securityContact", "security@example.com", "fallbackLanguage", "de"))).status())
                .isEqualTo(200);
        assertThat(this.log(admin, "SETTINGS_CHANGED")).contains("legal.gate-tokens", "legal.security-contact",
                "security@example.com", "legal.fallback-language");
        final String before = this.log(admin, "SETTINGS_CHANGED");
        admin.send("PATCH", "/api/v1/server/legal/settings", HttpTestClient.json(Map.of("gateTokens", true)));
        assertThat(this.log(admin, "SETTINGS_CHANGED")).as("an unchanged value is no change").isEqualTo(before);
    }

    @Test
    @DisplayName("a text no reader's page could show is refused at publishing, with the language, and can be saved")
    void unshowableTextsAreNotPublished() {
        final HttpTestClient admin = this.admin();
        this.document(admin, "terms", false);
        String revision = revision(this.draft(admin, "terms", "1"));
        final List<String> texts = List.of("> ".repeat(2_000) + "deep", "- ".repeat(10_000) + "deep",
                "1. ".repeat(200) + "deep", "_a".repeat(50_000), "**a *b ".repeat(3_000));
        for (final String text : texts) {
            final HttpTestClient.Answer saved = save(admin, "terms", "1", revision, Map.of("en", "Fine.", "de",
                    text));
            assertThat(saved.status()).as(saved.body()).isEqualTo(200);
            revision = revision(saved.tree());
            final HttpTestClient.Answer refused = publish(admin, "terms", "1", revision, true, true, null);
            assertThat(refused.status()).as(text.substring(0, 12)).isEqualTo(422);
            final JsonNode error = refused.tree().path("errors").get(0);
            assertThat(error.path("code").stringValue()).isEqualTo("TOO_COMPLEX");
            assertThat(error.path("language").stringValue()).isEqualTo("de");
        }
        final String rich = "# Title\n\n> > quoted\n\n" + "- - - ".repeat(60) + "\n\n- a\n  - b\n    1. c\n\n"
                + "```\n" + " ".repeat(180) + "x\n```\n\n" + "| **a** | _b_ |\n".repeat(200) + "\n"
                + "Some **bold** words. ".repeat(400);
        revision = revision(save(admin, "terms", "1", revision, Map.of("en", rich)).tree());
        final HttpTestClient.Answer published = publish(admin, "terms", "1", revision, true, true, null);
        assertThat(published.status()).as(published.body()).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"changeNote", "title", "summary", "body"})
    @DisplayName("characters the database cannot hold are refused with a reason, never a server error")
    void unstorableCharactersAreRefused(@NotNull final String field) {
        final HttpTestClient admin = this.admin();
        this.document(admin, "terms", false);
        final String revision = revision(this.draft(admin, "terms", "1"));
        for (final String bad : List.of("a\\u0000b", "a\\ud800b")) {
            final Map<String, String> values = new HashMap<>(Map.of("changeNote", "note", "title", "Terms",
                    "summary", "short", "body", "text"));
            values.put(field, bad);
            final HttpTestClient.Answer answer = admin.send("PUT", DOCUMENTS + "/terms/versions/1",
                    ("{\"revision\":\"%s\",\"changeNote\":\"%s\",\"texts\":[{\"language\":\"en\",\"title\":\"%s\","
                            + "\"summary\":\"%s\",\"body\":\"%s\"}]}").formatted(revision, values.get("changeNote"),
                            values.get("title"), values.get("summary"), values.get("body")));
            assertThat(answer.status()).as(field + " " + bad + ": " + answer.body()).isEqualTo(422);
        }
        assertThat(this.revisionOf(admin, "terms", "1")).isEqualTo(revision);
    }

    @Test
    @DisplayName("names with characters the database cannot hold name nothing, wherever they are sent")
    void unstorableNamesNameNothing() {
        final HttpTestClient admin = this.admin();
        this.document(admin, "terms", false);
        this.published(admin, "terms", "1", "Text.", true, true);
        assertThat(admin.send("POST", DOCUMENTS + "/terms/versions",
                "{\"label\":\"2\",\"copyFrom\":\"a\\u0000\"}").status()).isEqualTo(404);
        assertThat(admin.send("GET", "/api/v1/legal/documents/terms/versions/a%00", null).status()).isIn(400, 404);
        assertThat(admin.send("PATCH", "/api/v1/server/legal/settings",
                "{\"securityContact\":\"a\\u0000b@example.com\"}").status()).isEqualTo(422);
    }

    @Test
    @DisplayName("the day a version applies from is a plain date, the same for every reader")
    void theEffectiveDateIsAPlainDate() {
        final HttpTestClient admin = this.admin();
        final HttpTestClient reader = admin.createUser(this.port, "reader");
        this.document(admin, "terms", true);
        final String revision = revision(save(admin, "terms", "1", revision(this.draft(admin, "terms", "1")),
                Map.of("en", "Text.")).tree());
        assertThat(publish(admin, "terms", "1", revision, true, true, "2026-12-01T23:00:00Z").status())
                .as("a moment is no date").isEqualTo(400);
        final HttpTestClient.Answer published = publish(admin, "terms", "1", revision, true, true, "2026-12-01");
        assertThat(published.status()).as(published.body()).isEqualTo(200);
        assertThat(published.tree().path("effectiveAt").stringValue()).isEqualTo("2026-12-01");
        assertThat(reader.send("GET", "/api/v1/legal", null).tree().path("documents").get(0).path("effectiveAt")
                .stringValue()).isEqualTo("2026-12-01");
        assertThat(reader.send("GET", "/api/v1/legal/documents/terms", null).tree().path("effectiveAt")
                .stringValue()).isEqualTo("2026-12-01");
        assertThat(reader.send("GET", "/api/v1/legal/agreements/pending", null).tree().path("pending").get(0)
                .path("effectiveAt").stringValue()).isEqualTo("2026-12-01");
    }

    /**
     * Signs in as the administrator in a new browser, creating the account on first use.
     *
     * @return the browser
     */
    @NotNull
    private HttpTestClient admin() {
        return new HttpTestClient(this.port).loginAsAdministrator();
    }

    /**
     * Creates a public document.
     *
     * @param admin          the administrator's browser
     * @param slug           the slug
     * @param needsAgreement whether people must agree
     */
    private void document(@NotNull final HttpTestClient admin, @NotNull final String slug,
                          final boolean needsAgreement) {
        final HttpTestClient.Answer created = admin.send("POST", DOCUMENTS, HttpTestClient.json(Map.of("slug", slug,
                "kind", "TERMS", "needsAgreement", needsAgreement, "publicReading", true)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    /**
     * Creates an empty draft.
     *
     * @param admin the administrator's browser
     * @param slug  the document
     * @param label the draft's label
     * @return the draft
     */
    @NotNull
    private JsonNode draft(@NotNull final HttpTestClient admin, @NotNull final String slug,
                           @NotNull final String label) {
        final HttpTestClient.Answer created = admin.send("POST", DOCUMENTS + "/" + slug + "/versions",
                HttpTestClient.json(Map.of("label", label)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree();
    }

    /**
     * Writes and publishes a version with one English text.
     *
     * @param admin   the administrator's browser
     * @param slug    the document
     * @param label   the version's label
     * @param body    its text
     * @param reagree whether everyone must agree again
     * @param current whether it becomes current
     */
    private void published(@NotNull final HttpTestClient admin, @NotNull final String slug,
                           @NotNull final String label, @NotNull final String body, final boolean reagree,
                           final boolean current) {
        final HttpTestClient.Answer saved = save(admin, slug, label, revision(this.draft(admin, slug, label)),
                Map.of("en", body));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        final HttpTestClient.Answer published = publish(admin, slug, label, revision(saved.tree()), reagree, current,
                null);
        assertThat(published.status()).as(published.body()).isEqualTo(200);
    }

    /**
     * Saves the texts of a draft.
     *
     * @param admin    the administrator's browser
     * @param slug     the document
     * @param label    the draft's label
     * @param revision the revision the texts are based on, or {@code null} to name none
     * @param bodies   the body per language
     * @return the answer
     */
    @NotNull
    static HttpTestClient.Answer save(@NotNull final HttpTestClient admin, @NotNull final String slug,
                                      @NotNull final String label, @Nullable final String revision,
                                      @NotNull final Map<String, String> bodies) {
        final List<Map<String, String>> texts = new ArrayList<>();
        bodies.forEach((language, body) -> texts.add(Map.of("language", language, "title", slug, "body", body)));
        final Map<String, Object> change = new LinkedHashMap<>();
        change.put("revision", revision);
        change.put("texts", texts);
        return admin.send("PUT", DOCUMENTS + "/" + slug + "/versions/" + encoded(label),
                HttpTestClient.json(change));
    }

    /**
     * Publishes a draft.
     *
     * @param admin       the administrator's browser
     * @param slug        the document
     * @param label       the draft's label
     * @param revision    the revision to publish, or {@code null} to name none
     * @param reagree     whether everyone must agree again
     * @param makeCurrent whether it becomes current
     * @param effectiveAt from when it applies, or {@code null}
     * @return the answer
     */
    @NotNull
    static HttpTestClient.Answer publish(@NotNull final HttpTestClient admin, @NotNull final String slug,
                                         @NotNull final String label, @Nullable final String revision,
                                         final boolean reagree, final boolean makeCurrent,
                                         @Nullable final String effectiveAt) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("revision", revision);
        body.put("reagree", reagree);
        body.put("makeCurrent", makeCurrent);
        body.put("effectiveAt", effectiveAt);
        return admin.send("POST", DOCUMENTS + "/" + slug + "/versions/" + encoded(label) + "/publish",
                HttpTestClient.json(body));
    }

    /**
     * Deletes a draft.
     *
     * @param admin    the administrator's browser
     * @param slug     the document
     * @param label    the draft's label
     * @param revision the revision to delete
     * @return the answer
     */
    @NotNull
    static HttpTestClient.Answer delete(@NotNull final HttpTestClient admin, @NotNull final String slug,
                                        @NotNull final String label, @NotNull final String revision) {
        return admin.send("DELETE", DOCUMENTS + "/" + slug + "/versions/" + encoded(label) + "?revision="
                + encoded(revision), null);
    }

    /**
     * Deletes a document.
     *
     * @param admin     the administrator's browser
     * @param slug      the document
     * @param revisions the revisions of the drafts the administrator saw
     * @return the answer
     */
    @NotNull
    static HttpTestClient.Answer deleteDocument(@NotNull final HttpTestClient admin, @NotNull final String slug,
                                                @NotNull final List<String> revisions) {
        return admin.send("DELETE", DOCUMENTS + "/" + slug + revisions.stream().map(revision -> "revision="
                + encoded(revision)).collect(Collectors.joining("&", revisions.isEmpty() ? "" : "?", "")), null);
    }

    /**
     * Agrees to the current version of a document, which has to be pending for the person.
     *
     * @param person the person's browser
     * @param slug   the document
     * @param label  the current version's label
     */
    private void accept(@NotNull final HttpTestClient person, @NotNull final String slug,
                        @NotNull final String label) {
        final String hash = person.send("GET", "/api/v1/legal/agreements/pending", null).tree().path("pending")
                .get(0).path("sha256").stringValue();
        assertThat(person.send("POST", "/api/v1/legal/agreements", HttpTestClient.json(Map.of("versions",
                List.of(Map.of("slug", slug, "label", label, "sha256", hash))))).status()).isEqualTo(200);
    }

    /**
     * Reads a version of a document.
     *
     * @param admin the administrator's browser
     * @param slug  the document
     * @param label the version's label
     * @return the version
     */
    @NotNull
    private JsonNode version(@NotNull final HttpTestClient admin, @NotNull final String slug,
                             @NotNull final String label) {
        for (final JsonNode version : admin.send("GET", DOCUMENTS + "/" + slug, null).tree().path("versions")) {
            if (label.equals(version.path("label").stringValue())) {
                return version;
            }
        }
        throw new AssertionError(slug + " has no version " + label);
    }

    /**
     * Reads the bodies of a version.
     *
     * @param admin the administrator's browser
     * @param slug  the document
     * @param label the version's label
     * @return the bodies, by language
     */
    @NotNull
    private List<String> bodies(@NotNull final HttpTestClient admin, @NotNull final String slug,
                                @NotNull final String label) {
        return this.version(admin, slug, label).path("texts").findValuesAsString("body");
    }

    /**
     * Reads the revision of a stored draft.
     *
     * @param admin the administrator's browser
     * @param slug  the document
     * @param label the draft's label
     * @return the revision
     */
    @NotNull
    private String revisionOf(@NotNull final HttpTestClient admin, @NotNull final String slug,
                              @NotNull final String label) {
        return revision(this.version(admin, slug, label));
    }

    /**
     * Reads the security log's entries of a kind.
     *
     * @param admin the administrator's browser
     * @param kind  the kind
     * @return the answer's text
     */
    @NotNull
    private String log(@NotNull final HttpTestClient admin, @NotNull final String kind) {
        final HttpTestClient.Answer answer = admin.send("GET", "/api/v1/security-events?kind=" + kind, null);
        assertThat(answer.status()).isEqualTo(200);
        return answer.body();
    }

    /**
     * Returns the revision of a version as answered.
     *
     * @param version the version
     * @return the revision, {@code none} if the answer has none
     */
    @NotNull
    static String revision(@NotNull final JsonNode version) {
        return version.path("revision").asString("none");
    }

    /**
     * Encodes a part of an address.
     *
     * @param part the part
     * @return the encoded part
     */
    @NotNull
    private static String encoded(@NotNull final String part) {
        return URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20");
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
