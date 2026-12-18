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

package de.splatgames.parison.server.platform.modules.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import de.splatgames.parison.module.api.action.Actions;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.modules.action.dto.ActionViews;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The ways a module action fails, and what each leaves behind: a refusal names its cause, and a failed action changes
 * nothing at all, however deeply the failure sat in its nested calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Module actions fail whole and change nothing")
final class ActionFailureTest {

    /**
     * The JSON mapper the inputs are built with.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The rig.
     */
    @NotNull
    private final ActionRig rig = new ActionRig();

    /**
     * Creates the test.
     */
    ActionFailureTest() {
    }

    /**
     * Builds a title input.
     *
     * @param document the document
     * @param title    the title
     * @return the input
     */
    @NotNull
    private static JsonNode title(@NotNull final UUID document, @NotNull final String title) {
        final ObjectNode node = JSON.createObjectNode();
        node.put("document", document.toString());
        node.put("title", title);
        return node;
    }

    /**
     * Runs an action of the bench as the rig's person.
     *
     * @param runner the runner
     * @param name   the action's name
     * @param input  the input
     * @return the answer
     */
    @NotNull
    private ActionViews.Answer bench(@NotNull final ActionRunner runner,
                               @NotNull final String name,
                               @Nullable final JsonNode input) {
        return runner.run(ActionRig.PROJECT, Workbench.Bench.ID.value(), name, 1, input, this.rig.person);
    }

    /**
     * Asserts that nothing was written and no transaction ran.
     */
    private void nothingWritten() {
        verifyNoInteractions(this.rig.patches);
        assertThat(this.rig.transactions.committed()).isZero();
    }

    /**
     * Returns the status of a refusal.
     *
     * @param thrown the refusal
     * @return its status
     */
    @NotNull
    private static HttpStatus status(@NotNull final Throwable thrown) {
        return ((ApiException) thrown).status();
    }

    @Test
    @DisplayName("an action that changes the bench and, nested, the shelf stores both together under the person")
    void storesTheWholeUnitUnderThePerson() {
        final ActionViews.Answer answer = this.bench(this.rig.runner(), "both", title(Workbench.BENCH_DOC, "Oak"));

        assertThat(answer.stored()).isEqualTo(2);
        assertThat(answer.output().get("text").asString()).isEqualTo("both");
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<PathEdit>> edits = ArgumentCaptor.forClass(List.class);
        final ArgumentCaptor<Actor> actor = ArgumentCaptor.forClass(Actor.class);
        verify(this.rig.patches).apply(actor.capture(), edits.capture());
        assertThat(edits.getValue()).extracting(PathEdit::documentId)
                .containsExactly(Workbench.BENCH_DOC, Workbench.SHELF_DOC);
        assertThat(actor.getValue().isAgent()).isFalse();
        assertThat(actor.getValue().person().id()).isEqualTo(this.rig.person.id());
        assertThat(this.rig.transactions.committed()).isEqualTo(1);
    }

    @Test
    @DisplayName("a person without the right to change the bench is refused, and nothing changes")
    void refusesWithoutRights() {
        this.rig.access.module(Workbench.Bench.ID.value(), ModuleAccess.READ);

        assertThatThrownBy(() -> this.bench(this.rig.runner(), "both", title(Workbench.BENCH_DOC, "Oak")))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.CONFLICT))
                .hasMessageContaining("You may not ")
                .hasMessageContaining("acme.bench");
        this.nothingWritten();
    }

    @Test
    @DisplayName("an action of a module that is switched off is not found")
    void refusesAModuleThatIsOff() {
        this.rig.enabled.remove(Workbench.Bench.ID);

        assertThatThrownBy(() -> this.bench(this.rig.runner(), "read", title(Workbench.BENCH_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.NOT_FOUND));
        this.nothingWritten();
    }

    @Test
    @DisplayName("a nested action of a dependency that is switched off is refused, and nothing changes")
    void refusesANestedModuleThatIsOff() {
        this.rig.enabled.remove(Workbench.Shelf.ID);

        assertThatThrownBy(() -> this.bench(this.rig.runner(), "both", title(Workbench.BENCH_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        this.nothingWritten();
    }

    @Test
    @DisplayName("an unknown action, a wrong version and an unfit input are refused before module code runs")
    void refusesWhatDoesNotFit() {
        final ActionRunner runner = this.rig.runner();

        assertThatThrownBy(() -> this.bench(runner, "nope", title(Workbench.BENCH_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> runner.run(ActionRig.PROJECT, Workbench.Bench.ID.value(), "both", 2,
                title(Workbench.BENCH_DOC, "Oak"), this.rig.person))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.CONFLICT))
                .hasMessageContaining("version");
        final ObjectNode wrong = JSON.createObjectNode();
        wrong.put("document", 3);
        assertThatThrownBy(() -> this.bench(runner, "both", wrong))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> runner.run(ActionRig.PROJECT, "not a module", "both", 1, wrong, this.rig.person))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.NOT_FOUND));
        this.nothingWritten();
    }

    @Test
    @DisplayName("an exception in module code is the module's fault, and nothing changes")
    void containsAnException() {
        assertThatThrownBy(() -> this.bench(this.rig.runner(), "boom", title(Workbench.BENCH_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.BAD_GATEWAY))
                .hasMessageContaining("acme.bench")
                .hasMessageNotContaining("on purpose");
        this.nothingWritten();
    }

    @Test
    @DisplayName("an exception a module swallows from a nested action still fails the whole unit")
    void aSwallowedFaultStillFails() {
        assertThatThrownBy(() -> this.bench(this.rig.runner(), "swallow", title(Workbench.BENCH_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.BAD_GATEWAY))
                .hasMessageContaining("acme.shelf");
        this.nothingWritten();
    }

    @Test
    @DisplayName("a refusal by the module reaches the person with its sentence, and nothing changes")
    void passesOnARefusal() {
        assertThatThrownBy(() -> this.bench(this.rig.runner(), "refuse", title(Workbench.BENCH_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT))
                .hasMessageContaining("There is no bench called Oak");
        this.nothingWritten();
    }

    @Test
    @DisplayName("a reading action that returns changes, or returns nothing, is the module's fault")
    void refusesWhatTheActionDidNotDeclare() {
        final ActionRunner runner = this.rig.runner();

        assertThatThrownBy(() -> this.bench(runner, "sneaky", title(Workbench.BENCH_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.BAD_GATEWAY));
        assertThatThrownBy(() -> this.bench(runner, "empty", title(Workbench.BENCH_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.BAD_GATEWAY));
        this.nothingWritten();
    }

    @Test
    @DisplayName("an action that outlives its budget is stopped and changes nothing")
    void stopsAtTheBudget() {
        final ActionRunner runner = this.rig.runner(Duration.ofMillis(200));

        assertTimeoutPreemptively(Patience.of(Duration.ofSeconds(10)), () ->
                assertThatThrownBy(() -> this.bench(runner, "slow", title(Workbench.BENCH_DOC, "Oak")))
                        .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.BAD_GATEWAY))
                        .hasMessageContaining("did not finish"));
        this.nothingWritten();
    }

    /**
     * Code that ignores its interruption keeps its slot after the budget ran out, so a person who keeps asking cannot
     * pile up busy threads: the run beyond the limit is refused with a sentence that says why, and once the code
     * really ends its slot is free again.
     */
    @Test
    @DisplayName("code that outlives its budget keeps its slot until it really ends, and a run beyond the limit waits")
    void boundsCodeThatIgnoresTheBudget() {
        Workbench.RELEASE.set(false);
        final ActionRunner runner = this.rig.runner(Duration.ofMillis(50), new ActionRunner.Limits(2, 8, 32));
        try {
            assertTimeoutPreemptively(Patience.of(Duration.ofSeconds(10)), () -> {
                for (int run = 0; run < 2; run++) {
                    assertThatThrownBy(() -> this.bench(runner, "spin", title(Workbench.BENCH_DOC, "Oak")))
                            .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.BAD_GATEWAY));
                }
                assertThat(runner.busy()).isEqualTo(2);
                assertThatThrownBy(() -> this.bench(runner, "spin", title(Workbench.BENCH_DOC, "Oak")))
                        .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.TOO_MANY_REQUESTS))
                        .hasMessageContaining("still running")
                        .hasMessageContaining("Nothing was changed.");
                assertThat(runner.busy()).isEqualTo(2);
                Workbench.RELEASE.set(true);
                awaitIdle(runner);
                assertThat(this.bench(runner, "read", title(Workbench.BENCH_DOC, "Oak")).stored()).isZero();
            });
        } finally {
            Workbench.RELEASE.set(true);
        }
        this.nothingWritten();
    }

    /**
     * The limits per project and for the whole server hold as the one per person does, each with its own sentence.
     *
     * @param limits   the limits
     * @param sentence  a part of the refusal's sentence
     */
    @ParameterizedTest
    @MethodSource("limits")
    @DisplayName("the limits per project and for the server refuse a run beyond them")
    void boundsProjectsAndTheServer(@NotNull final ActionRunner.Limits limits, @NotNull final String sentence) {
        Workbench.RELEASE.set(false);
        final ActionRunner runner = this.rig.runner(Duration.ofMillis(50), limits);
        try {
            assertTimeoutPreemptively(Patience.of(Duration.ofSeconds(10)), () -> {
                assertThatThrownBy(() -> this.bench(runner, "spin", title(Workbench.BENCH_DOC, "Oak")))
                        .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.BAD_GATEWAY));
                assertThatThrownBy(() -> this.bench(runner, "spin", title(Workbench.BENCH_DOC, "Oak")))
                        .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.TOO_MANY_REQUESTS))
                        .hasMessageContaining(sentence);
                Workbench.RELEASE.set(true);
                awaitIdle(runner);
            });
        } finally {
            Workbench.RELEASE.set(true);
        }
    }

    /**
     * Returns limits of one run per project and per server, with the words of each refusal.
     *
     * @return the arguments
     */
    @NotNull
    static Stream<Arguments> limits() {
        return Stream.of(Arguments.of(new ActionRunner.Limits(4, 1, 8), "in this project"),
                Arguments.of(new ActionRunner.Limits(4, 8, 1), "on this server"));
    }

    /**
     * Waits until every run of a runner really ended, for at most five seconds.
     *
     * @param runner the runner
     * @throws InterruptedException if the test is interrupted
     */
    private static void awaitIdle(@NotNull final ActionRunner runner) throws InterruptedException {
        final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(5));
        while (runner.busy() > 0 && System.nanoTime() < until) {
            Thread.sleep(5);
        }
        assertThat(runner.busy()).as("runs still busy").isZero();
    }

    @Test
    @DisplayName("a nested action that changes a document of a third module is refused, and nothing changes")
    void refusesANestedEditIntoAThirdModule() {
        assertThatThrownBy(() -> this.bench(this.rig.runner(), "through", title(Workbench.ATTIC_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.CONFLICT))
                .hasMessageContaining("acme.shelf")
                .hasMessageContaining("acme.attic");
        this.nothingWritten();
    }

    @Test
    @DisplayName("an action of a module the caller does not depend on is refused")
    void refusesAModuleThatIsNoDependency() {
        assertThatThrownBy(() -> this.bench(this.rig.runner(), "stranger", title(Workbench.ATTIC_DOC, "Oak")))
                .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT))
                .hasMessageContaining("acme.attic");
        this.nothingWritten();
    }

    @Test
    @DisplayName("an action that runs itself ends at the depth bound with a refusal")
    void refusesACycle() {
        assertTimeoutPreemptively(Patience.of(Duration.ofSeconds(10)), () ->
                assertThatThrownBy(() -> this.bench(this.rig.runner(), "loop", title(Workbench.BENCH_DOC, "Oak")))
                        .satisfies(thrown -> assertThat(status(thrown)).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT))
                        .hasMessageContaining(String.valueOf(Actions.MAX_DEPTH)));
        this.nothingWritten();
    }

    @Test
    @DisplayName("reading actions running beside saves open no transaction and see the person")
    void readsBesideSaves() throws Exception {
        final ActionRunner runner = this.rig.runner();
        final ExecutorService pool = Executors.newFixedThreadPool(9);
        try {
            final Future<?> writer = pool.submit(() -> {
                for (int round = 0; round < 20; round++) {
                    this.bench(runner, "label", title(Workbench.BENCH_DOC, "Oak " + round));
                }
            });
            final List<Future<ActionViews.Answer>> readers = new ArrayList<>();
            for (int reader = 0; reader < 8; reader++) {
                final int which = reader;
                readers.add(pool.submit(() -> this.bench(runner, "read", title(Workbench.BENCH_DOC, "r" + which))));
            }
            writer.get(Patience.seconds(20), TimeUnit.SECONDS);
            for (int reader = 0; reader < readers.size(); reader++) {
                final ActionViews.Answer answer = readers.get(reader).get(Patience.seconds(20), TimeUnit.SECONDS);
                assertThat(answer.output().get("text").asString()).isEqualTo("r" + reader + " for Aiko");
                assertThat(answer.stored()).isZero();
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
        }
        assertThat(this.rig.transactions.committed()).isEqualTo(20);
        assertThat(this.rig.transactions.rolledBack()).isZero();
        verify(this.rig.patches, atLeastOnce()).apply(any(), anyList());
    }

    /**
     * Returns the seeds of the model test.
     *
     * @return the seeds
     */
    @NotNull
    static List<Long> seeds() {
        return Seeds.of(3, LongStream.rangeClosed(1, 24).map(seed -> seed * 0x9E3779B97F4A7C15L).toArray())
                .boxed().toList();
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("any tree of nested actions stores exactly what the model predicts, or nothing at all")
    void matchesTheModel(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 40; round++) {
            final ActionRig fresh = new ActionRig();
            final String script = Model.script(random, 0);
            final Model.Outcome expected = Model.outcome(script);
            final ObjectNode input = JSON.createObjectNode();
            input.put("script", script);
            input.put("offset", 0);
            final String context = "seed " + seed + " round " + round + " script " + script;
            try {
                final ActionViews.Answer answer = fresh.runner().run(ActionRig.PROJECT, Workbench.Bench.ID.value(),
                        "tree", 1, input, fresh.person);
                assertThat(expected.kind()).as(context).isEqualTo(Model.Kind.SUCCESS);
                assertThat(answer.stored()).as(context).isEqualTo(expected.edits().size());
                if (expected.edits().isEmpty()) {
                    verifyNoInteractions(fresh.patches);
                    continue;
                }
                @SuppressWarnings("unchecked")
                final ArgumentCaptor<List<PathEdit>> edits = ArgumentCaptor.forClass(List.class);
                verify(fresh.patches).apply(any(), edits.capture());
                final Set<String> stored = new HashSet<>();
                for (final PathEdit edit : edits.getValue()) {
                    stored.add(edit.documentId() + edit.path().toString());
                }
                assertThat(stored).as(context).isEqualTo(expected.edits());
            } catch (final ApiException refused) {
                assertThat(expected.kind()).as(context + ": " + refused.getMessage())
                        .isNotEqualTo(Model.Kind.SUCCESS);
                assertThat(refused.status()).as(context).isEqualTo(expected.kind() == Model.Kind.FAULT
                        ? HttpStatus.BAD_GATEWAY : HttpStatus.UNPROCESSABLE_CONTENT);
                verify(fresh.patches, never()).apply(any(), anyList());
            }
        }
    }

    /**
     * The model of a script: what it must store, or how it must fail.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Model {

        /**
         * Prevents instantiation.
         */
        private Model() {
        }

        /**
         * How a script ends.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        enum Kind {
            /** It stores its edits. */
            SUCCESS,
            /** A module refused and nothing was caught. */
            FAILURE,
            /** Some module threw, caught or not. */
            FAULT
        }

        /**
         * The predicted outcome.
         *
         * @param kind  how it ends
         * @param edits the document and path of every stored edit, for a success
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Outcome(@NotNull Kind kind, @NotNull Set<String> edits) {
        }

        /**
         * Generates a script whose nesting stays well inside the depth bound.
         *
         * @param random the randomness
         * @param depth  how deep this script sits
         * @return the script
         */
        @NotNull
        static String script(@NotNull final Random random, final int depth) {
            final StringBuilder script = new StringBuilder();
            final int length = 1 + random.nextInt(4);
            for (int token = 0; token < length; token++) {
                final int pick = random.nextInt(20);
                if (pick < 10) {
                    script.append('e');
                } else if (pick < 11) {
                    script.append('f');
                } else if (pick < 12) {
                    script.append('b');
                } else if (depth < 4 && pick < 16) {
                    script.append('[').append(script(random, depth + 1)).append(']');
                } else if (depth < 4) {
                    script.append("?[").append(script(random, depth + 1)).append(']');
                } else {
                    script.append('e');
                }
            }
            return script.toString();
        }

        /**
         * Predicts a script's outcome.
         *
         * @param script the outermost script, run by the bench
         * @return the outcome
         */
        @NotNull
        static Outcome outcome(@NotNull final String script) {
            final AtomicBoolean faulted = new AtomicBoolean();
            final Set<String> edits = new HashSet<>();
            final Kind kind = run(script, 0, Workbench.BENCH_DOC, edits, faulted);
            if (faulted.get()) {
                return new Outcome(Kind.FAULT, Set.of());
            }
            return kind == Kind.SUCCESS ? new Outcome(Kind.SUCCESS, edits) : new Outcome(Kind.FAILURE, Set.of());
        }

        /**
         * Runs a script in the model.
         *
         * @param script  the script
         * @param offset  where it starts in the outermost script
         * @param own     the document its edits go to
         * @param edits   receives its edits when it succeeds
         * @param faulted set when anything throws
         * @return how it ended
         */
        @NotNull
        private static Kind run(@NotNull final String script,
                                final int offset,
                                @NotNull final UUID own,
                                @NotNull final Set<String> edits,
                                @NotNull final AtomicBoolean faulted) {
            final Set<String> mine = new HashSet<>();
            int index = 0;
            while (index < script.length()) {
                final char token = script.charAt(index);
                if (token == 'e') {
                    mine.add(own + "/notes/n" + (offset + index));
                    index++;
                } else if (token == 'f') {
                    return Kind.FAILURE;
                } else if (token == 'b') {
                    faulted.set(true);
                    return Kind.FAULT;
                } else {
                    final boolean guarded = token == '?';
                    final int open = guarded ? index + 1 : index;
                    final int close = Workbench.closing(script, open);
                    final Set<String> nested = new HashSet<>();
                    final Kind kind = run(script.substring(open + 1, close), offset + open + 1,
                            Workbench.SHELF_DOC, nested, faulted);
                    if (kind == Kind.SUCCESS) {
                        mine.addAll(nested);
                    } else if (!guarded) {
                        return kind;
                    }
                    index = close + 1;
                }
            }
            edits.addAll(mine);
            return Kind.SUCCESS;
        }
    }
}
