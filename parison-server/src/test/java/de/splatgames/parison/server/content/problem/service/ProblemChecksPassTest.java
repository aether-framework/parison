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

package de.splatgames.parison.server.content.problem.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore.Listed;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.assertj.core.groups.Tuple;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the documents one pass of the problem checks reads and shares between its runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProblemChecksPassTest {

    /**
     * The module whose type the documents are of.
     */
    private static final ModuleId OWNER = ModuleId.of("acme.memo");

    /**
     * A module whose runs read the documents through a service of the owner.
     */
    private static final ModuleId BORROWER = ModuleId.of("acme.loan");

    /**
     * A type whose content a careless check can change.
     */
    private static final DocumentType<Memo> MEMO = DocumentType.of(OWNER, "memo", Memo.class);

    /**
     * The project.
     */
    private static final UUID PROJECT = UUID.randomUUID();

    /**
     * Counts the reads.
     */
    private final AtomicInteger reads = new AtomicInteger();

    /**
     * Tells the time; each read moves it on by {@link #perRead}.
     */
    private final SettableClock clock = new SettableClock();

    /**
     * How long each read takes.
     */
    private Duration perRead = Duration.ZERO;

    /**
     * Creates the test.
     */
    ProblemChecksPassTest() {
    }

    @Test
    @DisplayName("a module's runs share one read of a type, and what one module's check changes in it no other module "
            + "sees")
    void eachModuleGetsItsOwnContent() {
        final ProblemChecks.Pass pass = this.pass(memo("Alpha", 1), memo("Beta", 1));
        pass.documents(MEMO, BORROWER).documents().forEach(memo -> memo.content().text += " changed");

        assertThat(pass.documents(MEMO, OWNER).documents()).extracting(memo -> memo.content().text)
                .containsExactly("Alpha", "Beta");
        final int read = this.reads.get();
        assertThat(pass.documents(MEMO, OWNER).documents()).extracting(memo -> memo.content().text)
                .as("the owner's runs share their read").containsExactly("Alpha", "Beta");
        assertThat(this.reads.get()).isEqualTo(read);
    }

    @Test
    @DisplayName("a run gets each document as read, with the version and name of that read")
    void seenIsWhatWasRead() {
        final ProblemChecks.Pass pass = this.pass(memo("Old", 1));
        final ProblemChecks.Shared<Memo> shared = pass.documents(MEMO, OWNER);
        assertThat(shared.seen()).extracting(Listed::name, Listed::version).containsExactly(
                Tuple.tuple("Old", 2L));
        assertThat(shared.documents()).extracting(ProjectDocument::name).containsExactly("Old");
    }

    @Test
    @DisplayName("a shared read that takes longer than a run's budget fails the run and keeps nothing")
    void sharedReadsHaveABudget() {
        this.perRead = Duration.ofSeconds(3);
        final ProblemChecks.Pass pass = this.pass(memo("One", 1), memo("Two", 1), memo("Three", 1));
        assertThatThrownBy(() -> pass.documents(MEMO, OWNER)).isInstanceOf(IllegalStateException.class);
        assertThat(this.reads.get()).as("the read stopped once the budget was spent").isLessThan(3);
        assertThat(pass.held()).isZero();
    }

    @Test
    @DisplayName("a shared read that ran out of time fails the module's later runs of the pass at once, without "
            + "reading again")
    void timedOutReadsFailFast() {
        this.perRead = Duration.ofSeconds(3);
        final ProblemChecks.Pass pass = this.pass(memo("One", 1), memo("Two", 1), memo("Three", 1));
        assertThatThrownBy(() -> pass.documents(MEMO, OWNER)).isInstanceOf(IllegalStateException.class);
        final int read = this.reads.get();
        assertThatThrownBy(() -> pass.documents(MEMO, OWNER)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(OWNER.value() + "/memo");
        assertThat(this.reads.get()).as("the later run read nothing").isEqualTo(read);
        assertThat(pass.held()).isZero();
    }

    @Test
    @DisplayName("runs of a source with no known reads learn what to expect from the first of them that read "
            + "something, not from one that read nothing")
    void passesLearnFromRunsThatRead() {
        final ProblemChecks.Pass pass = this.pass(memo("Alpha", 1), memo("Beta", 1));
        final Set<String> memos = Set.of(OWNER.value() + "/memo");
        for (int run = 0; run < 3; run++) {
            pass.expect(BORROWER, "lent", null);
        }
        pass.done(BORROWER, "lent", null, Set.of());

        pass.documents(MEMO, BORROWER);
        pass.done(BORROWER, "lent", null, memos);
        assertThat(pass.held()).as("the last run is expected to read what the second read").isEqualTo(2);
        final int read = this.reads.get();
        pass.documents(MEMO, BORROWER);
        pass.done(BORROWER, "lent", null, memos);
        assertThat(this.reads.get()).isEqualTo(read);
        assertThat(pass.held()).isZero();
    }

    @Test
    @DisplayName("a pass holds a module's read only while a run still to come is expected to read it, and learns what "
            + "runs of a source with no known reads read from the first of them")
    void passesLetGoOfWhatNoRunStillNeeds() {
        final ProblemChecks.Pass pass = this.pass(memo("Alpha", 1), memo("Beta", 1));
        final Set<String> memos = Set.of(OWNER.value() + "/memo");
        pass.expect(OWNER, "first", memos);
        pass.expect(OWNER, "second", memos);
        pass.expect(BORROWER, "lent", null);
        pass.expect(BORROWER, "lent", null);

        pass.documents(MEMO, OWNER);
        pass.done(OWNER, "first", memos, memos);
        assertThat(pass.held()).as("the second run still reads the memos").isEqualTo(2);
        pass.documents(MEMO, OWNER);
        pass.done(OWNER, "second", memos, memos);
        assertThat(pass.held()).isZero();

        pass.documents(MEMO, BORROWER);
        pass.done(BORROWER, "lent", null, memos);
        assertThat(pass.held()).as("the other run of the source is expected to read what the first read")
                .isEqualTo(2);
        final int read = this.reads.get();
        pass.documents(MEMO, BORROWER);
        pass.done(BORROWER, "lent", null, memos);
        assertThat(this.reads.get()).isEqualTo(read);
        assertThat(pass.held()).isZero();
    }

    /**
     * Lists a memo.
     *
     * @param name    its name, also its content
     * @param version its version as listed; reads find the next one
     * @return the memo as listed
     */
    @NotNull
    private static Listed memo(@NotNull final String name, final long version) {
        return new Listed(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),
                OWNER.value(), "memo", name, null, version);
    }

    /**
     * Makes a pass over memos whose reads count, take {@link #perRead} each and find each memo one version further,
     * with its name as content.
     *
     * @param memos the memos as listed
     * @return the pass
     */
    @NotNull
    private ProblemChecks.Pass pass(@NotNull final Listed... memos) {
        final List<Listed> listed = List.of(memos);
        return new ProblemChecks.Pass(PROJECT, new ProblemChecks.Listing(listed), new MemoReader(listed),
                memo -> true, this.clock);
    }

    /**
     * Reads memos as listed, counting each read and moving the clock on by {@link #perRead}; each memo is found one
     * version further, with its name as content.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class MemoReader implements ProblemChecks.Reader {

        /**
         * The memos as listed.
         */
        @NotNull
        private final List<Listed> listed;

        /**
         * Creates the reader.
         *
         * @param listed the memos as listed
         */
        MemoReader(@NotNull final List<Listed> listed) {
            this.listed = listed;
        }

        /**
         * Reads a memo.
         *
         * @param <T>        the Java type of the content
         * @param projectId  the project
         * @param documentId the memo
         * @param type       the memo type
         * @return the memo one version further, empty if it is not listed
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public <T> Optional<ProjectContent.Read<T>> read(@NotNull final UUID projectId,
                                                         @NotNull final UUID documentId,
                                                         @NotNull final DocumentType<T> type) {
            ProblemChecksPassTest.this.reads.incrementAndGet();
            ProblemChecksPassTest.this.clock.advance(ProblemChecksPassTest.this.perRead);
            return this.listed.stream().filter(memo -> memo.id().equals(documentId)).findFirst().map(memo ->
                    new ProjectContent.Read<>(memo.version() + 1, memo.name(), (T) new Memo(memo.name())));
        }
    }

    /**
     * A memo's content, which a careless check can change.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Memo {

        /**
         * The text.
         */
        @NotNull
        private String text;

        /**
         * Creates the content.
         *
         * @param text the text
         */
        Memo(@NotNull final String text) {
            this.text = text;
        }
    }
}
