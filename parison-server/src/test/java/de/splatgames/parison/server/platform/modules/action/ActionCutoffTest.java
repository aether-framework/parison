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
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.platform.modules.action.dto.ActionViews;
import de.splatgames.parison.server.platform.modules.agent.ActiveDefinitions;
import de.splatgames.parison.server.platform.modules.agent.AgentContentFixtures;
import de.splatgames.parison.server.platform.modules.agent.CappedDocuments;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.testing.AgentAccess;
import de.splatgames.parison.server.testing.FileDatabase;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * An action that outlives its time while it reads an embedded H2 database in a file: the database must keep working
 * for everyone else, no committed write may be lost, and the action must stop reading once the person got the answer.
 *
 * <p>The database is opened with the plain {@code file:} file system on purpose, which a thread interrupt breaks for
 * the whole process: the tests hold only when the runner never interrupts module code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ActionCutoffTest {

    /**
     * Builds the inputs.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The project.
     */
    private static final UUID PROJECT = ActionRig.PROJECT;

    /**
     * How many documents each survey reads, one database read each.
     */
    private static final int SACKS = 4;

    /**
     * The directory of the database.
     */
    @TempDir
    private Path directory;

    /**
     * The rig, for the person and the edit router.
     */
    @NotNull
    private final ActionRig rig = new ActionRig();

    /**
     * Counts the documents read from the database by module code.
     */
    @NotNull
    private final AtomicLong reads = new AtomicLong();

    /**
     * The database, once a test opened it.
     */
    private FileDatabase database;

    /**
     * Closes the database.
     */
    @AfterEach
    void closeTheDatabase() {
        if (this.database != null) {
            this.database.close();
        }
    }

    @Test
    @DisplayName("an action reading the database past its time is answered with 502, stops reading, and breaks nothing")
    void cutsOffAnActionWithoutBreakingTheDatabase() throws Exception {
        this.database = new FileDatabase(this.directory, "file:");
        final Set<Long> committed = ConcurrentHashMap.newKeySet();
        for (long id = 1; id <= 20; id++) {
            this.database.commit(id);
            committed.add(id);
        }
        final ActionRunner runner = this.runner(Duration.ofMillis(150), ActionRunner.Limits.DEFAULT);
        final AtomicBoolean running = new AtomicBoolean(true);
        final ExecutorService writers = Executors.newVirtualThreadPerTaskExecutor();
        try {
            final Future<?> writer = writers.submit(() -> {
                long id = 1_000;
                while (running.get()) {
                    this.database.commit(id);
                    committed.add(id);
                    id++;
                }
                return null;
            });

            assertThatThrownBy(() -> this.grind(runner, 1_000_000))
                    .satisfies(thrown -> assertThat(((ApiException) thrown).status())
                            .isEqualTo(HttpStatus.BAD_GATEWAY))
                    .hasMessageContaining("did not finish");
            final long atAnswer = this.reads.get();
            running.set(false);
            writer.get(Patience.seconds(10), TimeUnit.SECONDS);
            awaitIdle(runner);
            assertThat(this.reads.get()).as("reads after the answer, at most the one under way")
                    .isLessThanOrEqualTo(atAnswer + 1);
        } finally {
            running.set(false);
            writers.shutdown();
            assertThat(writers.awaitTermination(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
        }

        for (long id = 100; id < 110; id++) {
            this.database.commit(id);
            committed.add(id);
        }
        assertThat(this.database.heavyRead()).isPositive();
        assertThat(this.database.ledger()).containsExactlyInAnyOrderElementsOf(committed);
        this.database.reopen();
        assertThat(this.database.ledger()).as("every committed write after reopening")
                .containsExactlyInAnyOrderElementsOf(committed);
    }

    @Test
    @DisplayName("an action that finishes in time reads what it needs and answers normally")
    void runsAnActionWithinItsTime() throws Exception {
        this.database = new FileDatabase(this.directory, "file:");
        final ActionRunner runner = this.runner(Duration.ofSeconds(30), ActionRunner.Limits.DEFAULT);

        final ActionViews.Answer answer = this.grind(runner, 2);

        assertThat(answer.output().get("text").asString()).isEqualTo("ground 2");
        assertThat(this.reads.get()).isEqualTo(2L * SACKS);
        assertThat(runner.busy()).isZero();
    }

    @Test
    @DisplayName("who got the answer of one action may run the next at once, even where only one run may be busy")
    void givesTheSlotBackBeforeTheAnswer() throws Exception {
        this.database = new FileDatabase(this.directory, "file:");
        final ActionRunner runner = this.runner(Duration.ofSeconds(30), new ActionRunner.Limits(1, 1, 1));

        for (int run = 0; run < 3_000; run++) {
            assertThat(this.grind(runner, 0).output().get("text").asString()).as("run %d", run).isEqualTo("ground 0");
            assertThat(runner.busy()).as("busy runs after answer %d", run).isZero();
        }
    }

    /**
     * Returns the seeds of the chaos test.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 7, 11, 23, 42, 101, 977, 4242, 31337);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("many actions with random limits and loads beside committing writers never lose a write or break "
            + "the database")
    void keepsTheDatabaseThroughManyCutOffActions(final long seed) throws Exception {
        this.database = new FileDatabase(this.directory, "file:");
        final Random random = new Random(seed);
        final List<ActionRunner> runners = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            runners.add(this.runner(Duration.ofMillis(20 + random.nextInt(380)), new ActionRunner.Limits(64, 64, 64)));
        }
        final Set<Long> committed = ConcurrentHashMap.newKeySet();
        final AtomicBoolean running = new AtomicBoolean(true);
        final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        try {
            final List<Future<?>> writers = new ArrayList<>();
            for (int writer = 0; writer < 3; writer++) {
                final long base = (writer + 1) * 1_000_000L;
                writers.add(pool.submit(() -> {
                    long id = base;
                    while (running.get()) {
                        this.database.commit(id);
                        committed.add(id);
                        id++;
                    }
                    return null;
                }));
            }
            final int runs = 6 + random.nextInt(10);
            final List<Future<?>> actions = new ArrayList<>();
            for (int run = 0; run < runs; run++) {
                final ActionRunner runner = runners.get(random.nextInt(runners.size()));
                final int rounds = random.nextInt(4) == 0 ? 1_000_000 : random.nextInt(40);
                actions.add(pool.submit(() -> {
                    try {
                        this.grind(runner, rounds);
                    } catch (final ApiException refused) {
                        assertThat(refused.status()).as("a run ends in time, past its time or beyond a limit")
                                .isIn(HttpStatus.BAD_GATEWAY, HttpStatus.TOO_MANY_REQUESTS);
                    }
                    return null;
                }));
            }
            for (final Future<?> action : actions) {
                action.get(Patience.seconds(30), TimeUnit.SECONDS);
            }
            for (final ActionRunner runner : runners) {
                awaitIdle(runner);
            }
            running.set(false);
            for (final Future<?> writer : writers) {
                writer.get(Patience.seconds(10), TimeUnit.SECONDS);
            }
        } finally {
            running.set(false);
            pool.shutdown();
            if (!pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)) {
                fail("the runs of seed " + seed + " did not end");
            }
        }

        assertThat(this.database.heavyRead()).isPositive();
        this.database.commit(1L);
        committed.add(1L);
        assertThat(this.database.ledger()).as("seed %d", seed).containsExactlyInAnyOrderElementsOf(committed);
        this.database.reopen();
        assertThat(this.database.ledger()).as("seed %d after reopening", seed)
                .containsExactlyInAnyOrderElementsOf(committed);
    }

    /**
     * Runs the mill's grinding action as the rig's person.
     *
     * @param runner the runner
     * @param rounds how many surveys the action runs, each reading every sack from the database
     * @return the answer
     */
    @NotNull
    private ActionViews.Answer grind(@NotNull final ActionRunner runner, final int rounds) {
        final ObjectNode input = JSON.createObjectNode();
        input.put("document", UUID.randomUUID().toString());
        input.put("title", Integer.toString(rounds));
        return runner.run(PROJECT, Mill.ID.value(), "grind", 1, input, this.rig.person);
    }

    /**
     * Creates a runner over the mill, whose documents read the database.
     *
     * @param budget how long an action may run
     * @param limits how many runs may be busy
     * @return the runner
     */
    @NotNull
    private ActionRunner runner(@NotNull final Duration budget, @NotNull final ActionRunner.Limits limits) {
        final AgentAccess access = new AgentAccess().module(Mill.ID.value(), ModuleAccess.CHANGE)
                .allow(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE);
        final Permissions permissions = mock(Permissions.class);
        when(permissions.of(eq(PROJECT), any())).thenReturn(access);
        final ActiveDefinitions definitions = new AgentContentFixtures.Fixed(List.of(ModuleDefinition.of(new Mill())));
        return new ActionRunner(definitions, new Calls(definitions), permissions, this.rig.router(), budget, limits);
    }

    /**
     * Waits until no run of a runner is busy, at most ten seconds.
     *
     * @param runner the runner
     * @throws InterruptedException if the test is interrupted
     */
    private static void awaitIdle(@NotNull final ActionRunner runner) throws InterruptedException {
        final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(10));
        while (runner.busy() > 0 && System.nanoTime() < until) {
            Thread.sleep(5);
        }
        assertThat(runner.busy()).as("runs still busy after their code was cut off").isZero();
    }

    /**
     * Opens calls whose documents read the database: every sack read is a read of the whole filler table.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Calls implements ModuleCalls {

        /**
         * The active modules.
         */
        @NotNull
        private final ActiveDefinitions definitions;

        /**
         * Creates the calls.
         *
         * @param definitions the active modules
         */
        Calls(@NotNull final ActiveDefinitions definitions) {
            this.definitions = definitions;
        }

        /**
         * Returns the mill in the project.
         *
         * @param access    the access
         * @param actor     who acts
         * @param projectId the project
         * @return the mill, or nothing outside the project
         */
        @NotNull
        @Override
        public Set<ModuleId> visibleModules(@NotNull final EffectiveAccess access,
                                            @NotNull final Actor actor,
                                            @NotNull final UUID projectId) {
            return projectId.equals(PROJECT) ? Set.of(Mill.ID) : Set.of();
        }

        /**
         * Opens a call whose documents read the database.
         *
         * @param access    the access
         * @param actor     who acts
         * @param projectId the project
         * @param module    the module
         * @return the call
         */
        @NotNull
        @Override
        public ModuleCall open(@NotNull final EffectiveAccess access,
                               @NotNull final Actor actor,
                               @NotNull final UUID projectId,
                               @NotNull final ModuleId module) {
            final ModuleCall.Lifetime lifetime = new ModuleCall.Lifetime();
            final CappedDocuments documents = new CappedDocuments(projectId, Set.of(module), access,
                    this.definitions, new Sacks(), lifetime::isOpen);
            return new ModuleCall(projectId, module, new ToolCaller(actor.person().displayName(), null),
                    documents.only(module), Services.none(), lifetime, document -> Optional.empty());
        }
    }

    /**
     * The mill's sacks, each read from the database.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Sacks implements CappedDocuments.Source {

        /**
         * Creates the source.
         */
        Sacks() {
        }

        /**
         * Lists the sacks.
         *
         * @return the sacks
         */
        @NotNull
        @Override
        public List<CappedDocuments.Stored> list() {
            final List<CappedDocuments.Stored> listed = new ArrayList<>();
            for (int sack = 0; sack < SACKS; sack++) {
                listed.add(new CappedDocuments.Stored(new UUID(7, sack), Mill.ID.value(), "sacks", "sack " + sack,
                        null));
            }
            return listed;
        }

        /**
         * Reads a sack, which reads the whole filler table.
         *
         * @param documentId the sack
         * @return its content
         */
        @NotNull
        @Override
        public JsonNode read(@NotNull final UUID documentId) {
            ActionCutoffTest.this.reads.incrementAndGet();
            try {
                ActionCutoffTest.this.database.heavyRead();
            } catch (final SQLException failed) {
                throw new IllegalStateException(failed);
            }
            final ObjectNode content = JSON.createObjectNode();
            content.put("title", "sack");
            return content;
        }

        /**
         * Returns no parts; sacks are whole documents.
         *
         * @param documentId the sack
         * @param prefix     the prefix of the part keys
         * @return nothing
         */
        @NotNull
        @Override
        public List<Map.Entry<String, JsonNode>> parts(@NotNull final UUID documentId, @NotNull final String prefix) {
            return List.of();
        }
    }

    /**
     * A module whose actions read documents from the database, again and again on request.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Mill implements ParisonModule {

        /**
         * The module's id.
         */
        static final ModuleId ID = ModuleId.of("acme.mill");

        /**
         * The sacks.
         */
        static final DocumentType<Workbench.Thing> SACKS_TYPE = DocumentType.of(ID, "sacks", Workbench.Thing.class);

        /**
         * Reads every sack and tells how many there are.
         */
        static final ActionRef<Workbench.Title, Workbench.Done> SURVEY = ActionRef.of(ID, "survey", 1,
                Workbench.Title.class, Workbench.Done.class);

        /**
         * Runs as many surveys as the input's title says.
         */
        static final ActionRef<Workbench.Title, Workbench.Done> GRIND = ActionRef.of(ID, "grind", 1,
                Workbench.Title.class, Workbench.Done.class);

        /**
         * Creates the module.
         */
        public Mill() {
        }

        /**
         * Defines the module.
         *
         * @param module the module's spec
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Mill");
            module.document(SACKS_TYPE).data(new DataVersion(1), new Workbench.Data())
                    .initial(() -> new Workbench.Thing(""));
            module.action(SURVEY, call -> new Workbench.Done(Integer.toString(
                    call.documents().documents(SACKS_TYPE).size()))).title("Survey").intent(ToolIntent.READ);
            module.action(GRIND, call -> {
                final int rounds = Integer.parseInt(call.input().title());
                for (int round = 0; round < rounds; round++) {
                    call.actions().run(SURVEY, call.input());
                }
                return new Workbench.Done("ground " + rounds);
            }).title("Grind").intent(ToolIntent.READ);
        }
    }
}
