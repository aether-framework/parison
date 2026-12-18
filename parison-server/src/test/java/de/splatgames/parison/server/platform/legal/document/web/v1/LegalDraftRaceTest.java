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

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalGateState;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Two operators change the same legal draft at the same moment, both from the text they see: exactly one of them
 * succeeds, the other is told, and what is stored or published is the winner's.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:legal-draft-model;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class LegalDraftRaceTest {

    /**
     * How often each pair of changes meets.
     */
    private static final int ROUNDS = 12;

    /**
     * The longest wait for one of the two, in seconds.
     */
    private static final long WAIT_SECONDS = Patience.seconds(20);

    /**
     * The address of the documents.
     */
    private static final String DOCUMENTS = "/api/v1/server/legal/documents";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Clears the rows of a round.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The gate, told that the documents are gone.
     */
    @Autowired
    private LegalGateState gate;

    /**
     * Removes the documents.
     */
    @AfterEach
    void removeDocuments() {
        this.jdbc.sql("UPDATE legal_document SET current_version_id = NULL").update();
        this.jdbc.sql("DELETE FROM legal_document").update();
        this.gate.invalidate();
    }

    @Test
    @DisplayName("two saves at once: one is stored, the other is refused and shown the stored text")
    void saveMeetsSave() throws Exception {
        final HttpTestClient anna = this.admin();
        final HttpTestClient ben = this.admin();
        for (int round = 0; round < ROUNDS; round++) {
            final String seen = this.fresh(anna);
            final List<HttpTestClient.Answer> answers = race(() -> save(anna, seen, "Anna"), () -> save(ben, seen,
                    "Ben"));
            assertThat(answers).extracting(HttpTestClient.Answer::status).as("round " + round)
                    .containsExactlyInAnyOrder(200, 409);
            final boolean annaWon = answers.getFirst().status() == 200;
            final String stored = annaWon ? "Anna" : "Ben";
            assertThat(body(draft(anna))).as("round " + round).isEqualTo(stored);
            assertThat(body(answers.get(annaWon ? 1 : 0).tree().path("current"))).as("round " + round)
                    .isEqualTo(stored);
        }
    }

    @Test
    @DisplayName("a save meets a publication: never is a text published that its publisher did not see")
    void saveMeetsPublish() throws Exception {
        final HttpTestClient anna = this.admin();
        final HttpTestClient ben = this.admin();
        for (int round = 0; round < ROUNDS; round++) {
            final String seen = this.fresh(anna);
            final List<HttpTestClient.Answer> answers = race(() -> save(anna, seen, "Anna"),
                    () -> LegalDocumentApiTest.publish(ben, "terms", "1", seen, true, true, null));
            assertThat(answers).extracting(HttpTestClient.Answer::status).as("round " + round)
                    .containsExactlyInAnyOrder(200, 409);
            final boolean saved = answers.getFirst().status() == 200;
            final JsonNode version = draft(anna);
            assertThat(version.path("state").stringValue()).as("round " + round).isEqualTo(saved ? "DRAFT"
                    : "PUBLISHED");
            assertThat(body(version)).as("round " + round).isEqualTo(saved ? "Anna" : "Seen by both");
        }
    }

    @Test
    @DisplayName("a save meets the deletion of the draft or of the document: a saved text is never deleted unseen")
    void saveMeetsDelete() throws Exception {
        final HttpTestClient anna = this.admin();
        final HttpTestClient ben = this.admin();
        for (int round = 0; round < ROUNDS; round++) {
            final boolean whole = round % 2 == 0;
            final String seen = this.fresh(anna);
            final List<HttpTestClient.Answer> answers = race(() -> save(anna, seen, "Anna"), () -> whole
                    ? LegalDocumentApiTest.deleteDocument(ben, "terms", List.of(seen))
                    : LegalDocumentApiTest.delete(ben, "terms", "1", seen));
            final List<Integer> statuses = answers.stream().map(HttpTestClient.Answer::status).toList();
            assertThat(statuses).as("round " + round).isIn(List.of(200, 409), List.of(404, 204));
            if (statuses.getFirst() == 200) {
                assertThat(body(draft(anna))).as("round " + round).isEqualTo("Anna");
            }
        }
    }

    /**
     * Signs an operator in.
     *
     * @return the browser
     */
    @NotNull
    private HttpTestClient admin() {
        return new HttpTestClient(this.port).loginAsAdministrator();
    }

    /**
     * Starts over with a document and a draft both operators see.
     *
     * @param admin a browser
     * @return the draft's revision
     */
    @NotNull
    private String fresh(@NotNull final HttpTestClient admin) {
        this.removeDocuments();
        assertThat(admin.send("POST", DOCUMENTS, HttpTestClient.json(Map.of("slug", "terms", "kind", "TERMS",
                "needsAgreement", false, "publicReading", true))).status()).isEqualTo(201);
        final HttpTestClient.Answer created = admin.send("POST", DOCUMENTS + "/terms/versions",
                HttpTestClient.json(Map.of("label", "1")));
        final HttpTestClient.Answer saved = save(admin, LegalDocumentApiTest.revision(created.tree()),
                "Seen by both");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        return LegalDocumentApiTest.revision(saved.tree());
    }

    /**
     * Saves one English text.
     *
     * @param admin    the browser
     * @param revision the revision seen
     * @param text     the text
     * @return the answer
     */
    @NotNull
    private static HttpTestClient.Answer save(@NotNull final HttpTestClient admin, @NotNull final String revision,
                                              @NotNull final String text) {
        return LegalDocumentApiTest.save(admin, "terms", "1", revision, Map.of("en", text));
    }

    /**
     * Reads the one version of the document.
     *
     * @param admin a browser
     * @return the version
     */
    @NotNull
    private static JsonNode draft(@NotNull final HttpTestClient admin) {
        return admin.send("GET", DOCUMENTS + "/terms", null).tree().path("versions").get(0);
    }

    /**
     * Reads the one text of a version.
     *
     * @param version the version
     * @return the text
     */
    @NotNull
    private static String body(@NotNull final JsonNode version) {
        return version.path("texts").get(0).path("body").stringValue();
    }

    /**
     * Runs two requests at the same moment.
     *
     * @param first  the first
     * @param second the second
     * @return their answers, in that order
     * @throws Exception if one of them fails or takes longer than the bound
     */
    @NotNull
    private static List<HttpTestClient.Answer> race(@NotNull final Callable<HttpTestClient.Answer> first,
                                                    @NotNull final Callable<HttpTestClient.Answer> second)
            throws Exception {
        final CyclicBarrier start = new CyclicBarrier(2);
        final ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            final Future<HttpTestClient.Answer> one = threads.submit(() -> {
                start.await(WAIT_SECONDS, TimeUnit.SECONDS);
                return first.call();
            });
            final Future<HttpTestClient.Answer> other = threads.submit(() -> {
                start.await(WAIT_SECONDS, TimeUnit.SECONDS);
                return second.call();
            });
            return List.of(one.get(WAIT_SECONDS, TimeUnit.SECONDS), other.get(WAIT_SECONDS, TimeUnit.SECONDS));
        } finally {
            threads.shutdownNow();
        }
    }
}
