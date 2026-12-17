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
package de.splatgames.parison.server.platform.legal.agreement.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.legal.agreement.dto.AgreementViews;
import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentKind;
import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentViews;
import de.splatgames.parison.server.platform.legal.document.service.LegalDocuments;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

/**
 * Runs random sequences of publishing (with and without asking again), switching agreement on and off and agreeing
 * (with the shown text or a stale one) against a small model of who must agree to what, and checks after every step
 * that the server's pending lists equal the model's and that a stale agreement never leaves a row.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:legal-agreement-model;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class AgreementModelChaosTest {

    /**
     * The documents of a run.
     */
    private static final List<String> DOCUMENTS = List.of("terms", "privacy");

    /**
     * The people of a run.
     */
    private static final List<String> PEOPLE = List.of("mia", "noah", "olga");

    /**
     * The steps of a run.
     */
    private static final int STEPS = 60;

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The documents.
     */
    @Autowired
    private LegalDocuments documents;

    /**
     * The agreements.
     */
    @Autowired
    private LegalAgreements agreements;

    /**
     * The gate's knowledge of whether anything is to agree to.
     */
    @Autowired
    private LegalGateState gate;

    /**
     * The accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * Reads and clears rows directly.
     */
    @Autowired
    private JdbcClient jdbc;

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
     * Ends the session and removes every document and agreement of the run.
     */
    @AfterEach
    void removeDocuments() {
        SecurityContextHolder.clearContext();
        this.jdbc.sql("DELETE FROM legal_agreement").update();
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
    void pendingFollowsTheModel(final long seed) {
        final HttpTestClient adminClient = new HttpTestClient(this.port).loginAsAdministrator();
        for (final String person : PEOPLE) {
            adminClient.createUser(this.port, person);
        }
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        // Agreements come from browser sessions only, so the run acts as one.
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("mia",
                null, List.of()));
        final Random random = new Random(seed);
        final Map<String, Integer> currentEpoch = new HashMap<>();
        final Map<String, Boolean> needs = new HashMap<>();
        final Map<String, Integer> versions = new HashMap<>();
        final Map<String, Integer> agreedEpoch = new HashMap<>();
        for (final String slug : DOCUMENTS) {
            this.documents.create(admin, new LegalDocumentViews.NewDocument(slug, LegalDocumentKind.TERMS, true,
                    true, null));
            needs.put(slug, true);
            versions.put(slug, 0);
            currentEpoch.put(slug, 0);
        }
        for (int step = 0; step < STEPS; step++) {
            final String slug = DOCUMENTS.get(random.nextInt(DOCUMENTS.size()));
            final String person = PEOPLE.get(random.nextInt(PEOPLE.size()));
            final String context = "seed " + seed + " step " + step;
            switch (random.nextInt(5)) {
                case 0 -> {
                    final int number = versions.merge(slug, 1, Integer::sum);
                    final boolean reagree = random.nextBoolean();
                    final String label = "v" + number;
                    final String created = this.documents.createDraft(admin, slug,
                            new LegalDocumentViews.NewDraft(label, null, null)).revision();
                    final String saved = this.documents.saveDraft(admin, slug, label,
                            new LegalDocumentViews.DraftChange(created, null, List.of(
                                    new LegalDocumentViews.TextChange("en", slug, null, slug + " text " + number))))
                            .revision();
                    this.documents.publish(admin, slug, label,
                            new LegalDocumentViews.Publish(saved, reagree, null, true));
                    final int previous = currentEpoch.get(slug);
                    currentEpoch.put(slug, previous == 0 ? 1 : reagree ? previous + 1 : previous);
                }
                case 1 -> {
                    final boolean next = !needs.get(slug);
                    this.documents.change(admin, slug, new LegalDocumentViews.DocumentChange(null, next, null, null));
                    needs.put(slug, next);
                }
                case 2, 3 -> {
                    final UserEntity who = this.users.findByUsername(person).orElseThrow();
                    final AgreementViews.Pending shown = this.agreements.pending(who, "en").stream()
                            .filter(entry -> entry.slug().equals(slug)).findFirst().orElse(null);
                    if (shown != null) {
                        this.agreements.accept(who, new AgreementViews.Accept(List.of(
                                new AgreementViews.AcceptVersion(slug, shown.label(), shown.sha256()))));
                        agreedEpoch.put(person + "/" + slug, currentEpoch.get(slug));
                    }
                }
                default -> {
                    final UserEntity who = this.users.findByUsername(person).orElseThrow();
                    final long before = this.rows();
                    if (versions.get(slug) > 0) {
                        final String label = "v" + versions.get(slug);
                        assertThatThrownBy(() -> this.agreements.accept(who, new AgreementViews.Accept(List.of(
                                new AgreementViews.AcceptVersion(slug, label, "a".repeat(64))))))
                                .as(context).isInstanceOf(ApiException.class);
                        assertThatThrownBy(() -> this.agreements.accept(who, new AgreementViews.Accept(List.of(
                                new AgreementViews.AcceptVersion(slug, "v" + (versions.get(slug) + 7),
                                        "a".repeat(64)))))).as(context).isInstanceOf(ApiException.class);
                    }
                    assertThat(this.rows()).as(context + ": a stale agreement leaves no row").isEqualTo(before);
                }
            }
            for (final String name : PEOPLE) {
                final UserEntity who = this.users.findByUsername(name).orElseThrow();
                final List<String> expected = DOCUMENTS.stream().filter(document -> needs.get(document)
                        && currentEpoch.get(document) > 0
                        && agreedEpoch.getOrDefault(name + "/" + document, 0) < currentEpoch.get(document)).sorted()
                        .toList();
                final List<String> actual = this.agreements.pending(who, "en").stream()
                        .map(AgreementViews.Pending::slug).sorted().toList();
                assertThat(actual).as(context + ": pending of " + name).isEqualTo(expected);
                assertThat(this.gate.pending(name).isEmpty()).as(context + ": gate of " + name)
                        .isEqualTo(expected.isEmpty());
            }
        }
    }

    /**
     * Counts the agreement rows.
     *
     * @return the number of rows
     */
    private long rows() {
        return this.jdbc.sql("SELECT COUNT(*) FROM legal_agreement").query(Long.class).single();
    }
}
