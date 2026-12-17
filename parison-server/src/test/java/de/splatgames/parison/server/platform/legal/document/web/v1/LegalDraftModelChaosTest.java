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
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalGateState;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Two operators work on the drafts of one document at the same time, in seeded random order: they look, write, save,
 * lose answers on the way, delete the draft or the whole document, start again and publish, each from what they last
 * saw.
 *
 * <p>The invariants after every step: a change succeeds exactly when its operator saw the stored text, a refused one
 * changes nothing and answers the stored text, and what is published is word for word what its publisher saw.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:legal-draft-model;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class LegalDraftModelChaosTest {

    /**
     * The steps of a run.
     */
    private static final int STEPS = 80;

    /**
     * The address of the document's versions.
     */
    private static final String VERSIONS = "/api/v1/server/legal/documents/terms/versions";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Clears the rows of a run.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The gate, told after each run that the documents are gone.
     */
    @Autowired
    private LegalGateState gate;

    /**
     * Returns the seeds of the run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13, 21, 34);
    }

    /**
     * Removes the document of the run.
     */
    @AfterEach
    void removeDocuments() {
        this.jdbc.sql("UPDATE legal_document SET current_version_id = NULL").update();
        this.jdbc.sql("DELETE FROM legal_document").update();
        this.gate.invalidate();
    }

    /**
     * Runs one seed.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void nobodyLosesOrPublishesUnseenText(final long seed) {
        final Operator[] operators = {
                new Operator(new HttpTestClient(this.port).loginAsAdministrator()),
                new Operator(new HttpTestClient(this.port).loginAsAdministrator())};
        createDocument(operators[0].client);
        final Random random = new Random(seed);
        int number = 1;
        String stored = null;
        String storedRevision = "";
        for (int step = 0; step < STEPS; step++) {
            final int who = random.nextInt(operators.length);
            final Operator operator = operators[who];
            final String label = "v" + number;
            final String context = "seed " + seed + " step " + step + " operator " + who;
            final boolean seen = stored != null && storedRevision.equals(operator.revision);
            switch (random.nextInt(stored == null ? 4 : 10)) {
                case 0 -> {
                    final HttpTestClient.Answer created = operator.client.send("POST", VERSIONS,
                            HttpTestClient.json(Map.of("label", label)));
                    assertThat(created.status()).as(context).isEqualTo(stored == null ? 201 : 409);
                    if (stored == null) {
                        stored = "";
                        storedRevision = LegalDocumentApiTest.revision(created.tree());
                    }
                }
                case 1, 2 -> {
                    operator.looked = true;
                    operator.revision = stored == null ? null : storedRevision;
                    operator.text = stored;
                }
                case 3 -> {
                    if (!operator.looked) {
                        break;
                    }
                    // Only a document that was never published can go, and only with the drafts its operator saw.
                    final boolean gone = number == 1 && (stored == null ? operator.revision == null : seen);
                    final HttpTestClient.Answer deleted = LegalDocumentApiTest.deleteDocument(operator.client, "terms",
                            operator.revision == null ? List.of() : List.of(operator.revision));
                    assertThat(deleted.status()).as(context + ": " + deleted.body()).isEqualTo(gone ? 204 : 409);
                    if (gone) {
                        stored = null;
                        createDocument(operator.client);
                    } else if (number == 1) {
                        final JsonNode drafts = deleted.tree().path("currentDocument").path("versions");
                        assertThat(drafts.size()).as(context).isEqualTo(stored == null ? 0 : 1);
                        if (stored != null) {
                            assertThat(body(drafts.get(0))).as(context).isEqualTo(stored);
                        }
                    }
                }
                case 4, 5, 6, 7 -> {
                    if (operator.revision == null) {
                        break;
                    }
                    final String text = "step " + step + " by " + who;
                    final HttpTestClient.Answer saved = LegalDocumentApiTest.save(operator.client, "terms", label,
                            operator.revision, Map.of("en", text));
                    assertThat(saved.status()).as(context + ": " + saved.body()).isEqualTo(seen ? 200 : 409);
                    if (seen) {
                        stored = text;
                        storedRevision = LegalDocumentApiTest.revision(saved.tree());
                        if (random.nextInt(4) > 0) {
                            // Otherwise the answer got lost, and the operator still holds what they saw before.
                            operator.revision = storedRevision;
                            operator.text = text;
                        }
                    } else {
                        assertThat(body(saved.tree().path("current"))).as(context).isEqualTo(stored);
                    }
                }
                case 8 -> {
                    if (operator.revision == null) {
                        break;
                    }
                    assertThat(LegalDocumentApiTest.delete(operator.client, "terms", label, operator.revision)
                            .status()).as(context).isEqualTo(seen ? 204 : 409);
                    if (seen) {
                        stored = null;
                    }
                }
                default -> {
                    // The document stays unpublished for a while, so that it can be deleted as a whole.
                    if (operator.revision == null || stored == null || stored.isEmpty() || step < STEPS / 2) {
                        break;
                    }
                    final HttpTestClient.Answer published = LegalDocumentApiTest.publish(operator.client, "terms",
                            label, operator.revision, true, true, null);
                    assertThat(published.status()).as(context).isEqualTo(seen ? 200 : 409);
                    if (seen) {
                        assertThat(new HttpTestClient(this.port).send("GET", "/api/v1/legal/documents/terms", null)
                                .tree().path("body").stringValue()).as(context).isEqualTo(operator.text);
                        stored = null;
                        number++;
                    }
                }
            }
            assertThat(this.stored(operators[0].client, "v" + number)).as(context).isEqualTo(stored);
        }
    }

    /**
     * Creates the document, without drafts.
     *
     * @param client a browser
     */
    private static void createDocument(@NotNull final HttpTestClient client) {
        assertThat(client.send("POST", "/api/v1/server/legal/documents", HttpTestClient.json(Map.of("slug", "terms",
                "kind", "TERMS", "needsAgreement", false, "publicReading", true))).status()).isEqualTo(201);
    }

    /**
     * Reads the stored text of a draft.
     *
     * @param client a browser
     * @param label  the draft's label
     * @return the text, empty for a draft without one, or {@code null} without the draft
     */
    @Nullable
    private String stored(@NotNull final HttpTestClient client, @NotNull final String label) {
        for (final JsonNode version : client.send("GET", "/api/v1/server/legal/documents/terms", null).tree()
                .path("versions")) {
            if (label.equals(version.path("label").stringValue())) {
                return body(version);
            }
        }
        return null;
    }

    /**
     * Reads the one text of a version.
     *
     * @param version the version
     * @return the text, empty without one
     */
    @NotNull
    private static String body(@NotNull final JsonNode version) {
        final List<String> bodies = version.path("texts").findValuesAsString("body");
        return bodies.isEmpty() ? "" : bodies.getFirst();
    }

    /**
     * One operator with what they last saw.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Operator {

        /**
         * The operator's browser.
         */
        @NotNull
        private final HttpTestClient client;

        /**
         * Whether they looked at the document at all.
         */
        private boolean looked;

        /**
         * The revision they saw, or {@code null} without one.
         */
        @Nullable
        private String revision;

        /**
         * The text they saw.
         */
        @Nullable
        private String text;

        /**
         * Creates an operator who has seen nothing.
         *
         * @param client the browser
         */
        private Operator(@NotNull final HttpTestClient client) {
            this.client = client;
        }
    }
}
