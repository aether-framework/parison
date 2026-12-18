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

package de.splatgames.parison.server.content.document.following;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.LongStream;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.node.ObjectNode;

/**
 * Deletes, types, moves and brings back lines at the same moment, and shows that the translation table ends in step
 * with the scene and holds every text the server accepted.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Import(OwnedTextStormTest.Counting.class)
final class OwnedTextStormTest extends StageServer {

    /**
     * The statements the server sent to its database since the test began.
     */
    @NotNull
    private static final AtomicLong STATEMENTS = new AtomicLong();

    /**
     * The directory with the modules' jars.
     */
    @NotNull
    private static final Path MODULES = StageFixture.build("owned-storm-" + System.getProperty("parison.test.fork",
            "1"));

    /**
     * Creates the test.
     */
    OwnedTextStormTest() {
        // Nothing to initialize.
    }

    /**
     * Points the server at the modules.
     *
     * @param registry the registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
        // These tests are about what follows, not about how long it may take on a busy machine.
        registry.add("parison.following.budget", () -> "20s");
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13, 21);
    }

    /**
     * Deletes a step and writes its text at the same moment, then puts it back while it is written again.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("deleting a line while it is written ends with the words kept and the table in step, in any order")
    void deleteRacesWrite(final long seed) {
        final ChaosRun run = new ChaosRun("a line deleted while it is written", seed);
        final ObjectNode racing = say("b", "end");
        final String scene = this.scene("Harbor", say("a", "calm"), racing);
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go 0.");
        String shown = "Go 0.";
        for (int round = 1; round <= 6; round++) {
            final String typed = "Go " + round + ".";
            final String before = shown;
            final boolean gone = round % 2 == 1;
            run.step((gone ? "delete" : "put back") + " b while typing " + typed);
            final long pause = run.below(30);
            final boolean typeLast = run.chance(0.5);
            final List<Callable<Boolean>> tasks = List.of(() -> {
                Thread.sleep(typeLast ? 0 : pause);
                return this.edit(this.mira, scene, gone ? without("b") : with(racing, null));
            }, () -> {
                Thread.sleep(typeLast ? pause : 0);
                return this.typedAtLast(run, scene, "s.b.text", typed, before);
            });
            run.require(run.burst(tasks).equals(List.of(true, true)), () -> "Both were to be stored");
            this.settle();
            this.check(run, scene, Map.of("s.a.text", "Wait.", "s.b.text", typed));
            run.require(this.active(scene).containsKey("s.b.text") != gone, () -> "The line is in the game exactly "
                    + "when the scene has it: " + this.rows(scene));
            shown = typed;
        }
    }

    /**
     * Lets two people change a scene and its texts at random, each step alone or three at once, while somebody now and
     * then holds the table so that following has to wait.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("whatever two people do to a scene at once, every accepted text is kept and the table is in step")
    void storm(final long seed) {
        final ChaosRun run = new ChaosRun("two people in one scene", seed);
        final List<ObjectNode> all = List.of(say("a", "calm"), block("b", "1", "2"), say("c", "end"),
                block("d", "1"));
        final List<String> slots = List.of("s.a.text", "s.b.l.1", "s.b.l.2", "s.c.text", "s.d.l.1");
        final String scene = this.scene("Harbor", all.toArray(ObjectNode[]::new));
        final Map<String, String> texts = new TreeMap<>();
        for (final String slot : slots) {
            this.write(scene, slot, slot + " 0");
            texts.put(slot, slot + " 0");
        }
        for (int round = 1; round <= 14; round++) {
            final String slot = run.pick(slots);
            final String typed = slot + " " + round;
            final ObjectNode step = run.pick(all);
            final ObjectNode other = run.pick(all);
            final int place = run.below(4);
            run.step("type " + typed + ", change " + step.get("id") + " and " + other.get("id") + " at " + place);
            final List<Callable<Boolean>> tasks = new ArrayList<>();
            tasks.add(() -> this.typedAtLast(run, scene, slot, typed, texts.get(slot)));
            final String id = step.get("id").stringValue();
            tasks.add(run.chance(0.6) ? () -> this.edit(this.mira, scene, without(id))
                    : () -> this.edit(this.mira, scene, with(step, place)));
            tasks.add(() -> this.edit(this.olga, scene, with(other, place)));
            final boolean atOnce = run.chance(0.7);
            final Runnable work = () -> {
                if (atOnce) {
                    run.require(run.burst(tasks).stream().allMatch(stored -> stored), () -> "All were to be stored");
                } else {
                    this.edit(this.mira, scene, without(id));
                    this.edit(this.olga, scene, with(other, place));
                }
            };
            if (!atOnce && run.chance(0.5)) {
                run.step("while somebody holds the table");
                this.holding(this.table(), work);
            } else {
                work.run();
            }
            if (atOnce) {
                texts.put(slot, typed);
            }
            this.settle();
            this.check(run, scene, texts);
        }
        this.edit(this.olga, scene, ignored -> all);
        run.require(this.active(scene).equals(texts), () -> "With every step back, every text is in the game: "
                + this.rows(scene));
        run.require(this.debts() == 0, () -> "No work is left behind");
    }

    /**
     * Lets two people type the first text of the same new line at the same moment, first in a project without any
     * table, and then in new lines of the scene.
     */
    @Test
    @DisplayName("two first texts of one new line at once make one row, and the other person hears that theirs waits")
    void twoFirstTexts() {
        final ChaosRun run = new ChaosRun("two first texts of one line", 1);
        final int rounds = 12;
        final ObjectNode[] steps = new ObjectNode[rounds];
        for (int round = 0; round < rounds; round++) {
            steps[round] = say("n" + round, "new");
        }
        final String scene = this.scene("Harbor", steps);
        final Map<String, String> texts = new TreeMap<>();
        for (int round = 0; round < rounds; round++) {
            final String slot = "s.n" + round + ".text";
            final List<HttpTestClient> people = List.of(this.olga, this.mira);
            final List<String> typed = List.of("Olga " + round + ".", "Mira " + round + ".");
            run.step("both type into " + slot);
            final List<Callable<HttpTestClient.Answer>> tasks = List.of(
                    () -> this.type(this.olga, scene, slot, typed.get(0), ""),
                    () -> this.type(this.mira, scene, slot, typed.get(1), ""));
            final List<HttpTestClient.Answer> answers = new ArrayList<>(run.burst(tasks));
            // An editor sends a text again when it was refused and the line still has no other one.
            for (int again = 0; again < 2 * people.size() && !this.hasRow(scene, slot); again++) {
                final int person = again % people.size();
                answers.set(person, this.type(people.get(person), scene, slot, typed.get(person), ""));
            }
            this.settle();
            final int winner = answers.get(0).status() == 200 ? 0 : 1;
            final int other = 1 - winner;
            final String story = answers.toString();
            run.require(answers.get(winner).status() == 200, () -> "One of them is stored: " + story);
            texts.put(slot, typed.get(winner));
            this.check(run, scene, texts);
            run.require(answers.get(other).status() == 409 || answers.get(other).status() == 422, () -> "The other one "
                    + "is refused, not lost: " + story);
            final HttpTestClient.Answer late = this.type(people.get(other), scene, slot, typed.get(other), "");
            run.require(late.status() >= 400 && late.status() < 500 && late.body().contains(typed.get(other)),
                    () -> "The refusal names what waits: " + late.status() + " " + late.body());
            this.check(run, scene, texts);
            // Having seen the other text, the person keeps their own.
            this.type(people.get(other), scene, slot, typed.get(other), typed.get(winner));
            texts.put(slot, typed.get(other));
            this.settle();
            this.check(run, scene, texts);
        }
    }

    @Test
    @DisplayName("a save of a scene with 5,000 written lines is answered quickly")
    void large() {
        // Only this test has requests that large: 5,000 lines of work in a few of them, on a machine that builds.
        this.olga.allowing(Patience.of(Duration.ofSeconds(60)));
        final int size = 5_000;
        final ObjectNode[] steps = new ObjectNode[size];
        final List<Map<String, String>> lines = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            steps[index] = say("n" + index, "note " + index);
            lines.add(Map.of("slot", "s.n" + index + ".text", "text", "Line " + index, "shown", ""));
        }
        final String scene = this.scene("Long", steps);
        final int paste = 100;
        long typed = 0;
        for (int from = 0; from < size; from += paste) {
            final long begun = System.nanoTime();
            final HttpTestClient.Answer stored = this.types(this.olga, scene, lines.subList(from, from + paste));
            assertThat(stored.status()).as(stored.body()).isEqualTo(200);
            typed = System.nanoTime() - begun;
            // The history joins what is stored within minutes; a script grows over days.
            this.clock.advance(Duration.ofMinutes(11));
        }
        this.settle();
        long same = Long.MAX_VALUE;
        long changed = Long.MAX_VALUE;
        for (int attempt = 0; attempt < 5; attempt++) {
            long begun = System.nanoTime();
            final ObjectNode titled = content(steps);
            titled.put("title", "Take " + attempt);
            assertThat(this.put(this.olga, scene, titled, this.version(scene)).status()).isEqualTo(200);
            same = Math.min(same, System.nanoTime() - begun);
            steps[attempt] = say("n" + attempt, "another note " + attempt);
            begun = System.nanoTime();
            this.save(scene, steps);
            changed = Math.min(changed, System.nanoTime() - begun);
        }
        System.out.printf("5,000 lines: a save whose rows stay took %d ms, one that changes a row %d ms, the last "
                + "paste of %d lines %d ms%n", same / 1_000_000, changed / 1_000_000, paste, typed / 1_000_000);
        assertThat(this.debts()).as("followed within the save").isZero();
        assertThat(this.differences(scene)).isEmpty();
        assertThat(Duration.ofNanos(changed)).isLessThan(Patience.of(Duration.ofSeconds(5)));
    }

    @Test
    @DisplayName("a paste of 100 lines needs no statements of its own for each line")
    void statementsDoNotGrowWithTheLines() {
        final List<Map<String, String>> lines = new ArrayList<>();
        final ObjectNode[] steps = new ObjectNode[111];
        for (int index = 0; index < steps.length; index++) {
            steps[index] = say("n" + index, "note " + index);
            lines.add(Map.of("slot", "s.n" + index + ".text", "text", "Line " + index, "shown", ""));
        }
        final String scene = this.scene("Counted", steps);
        // The first text of a project makes its table; that is no part of what is compared.
        assertThat(this.types(this.olga, scene, lines.subList(0, 1)).status()).isEqualTo(200);
        this.clock.advance(Duration.ofMinutes(11));
        this.settle();
        final long few = this.statementsOf(scene, lines.subList(1, 11));
        this.clock.advance(Duration.ofMinutes(11));
        this.settle();
        final long many = this.statementsOf(scene, lines.subList(11, 111));
        // The server's background work sends a few statements of its own meanwhile; one per line would be 90 more.
        assertThat(many).as("statements of a paste of 100 lines, against 10").isLessThan(few + 45);
    }

    /**
     * Types lines and counts the statements the server sent meanwhile.
     *
     * @param scene the scene
     * @param lines the lines
     * @return the number of statements
     */
    private long statementsOf(@NotNull final String scene, @NotNull final List<Map<String, String>> lines) {
        final long before = STATEMENTS.get();
        final HttpTestClient.Answer stored = this.types(this.olga, scene, lines);
        assertThat(stored.status()).as(stored.body()).isEqualTo(200);
        this.settle();
        return STATEMENTS.get() - before;
    }

    /**
     * Counts the statements of the server's database connections.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class Counting {

        /**
         * Creates the configuration.
         */
        Counting() {
            // Nothing to initialize.
        }

        /**
         * Wraps the server's data source, so that every statement it prepares or creates is counted.
         *
         * @return the processor
         */
        @Bean
        @NotNull
        static BeanPostProcessor countStatements() {
            return new Wrapping();
        }

        /**
         * Wraps the server's data source.
         */
        private static final class Wrapping implements BeanPostProcessor {

            /**
             * Creates the processor.
             */
            Wrapping() {
                // Nothing to initialize.
            }

            /**
             * Wraps the server's data source.
             *
             * @param bean the bean
             * @param name its name
             * @return the data source with counting connections, any other bean as it is
             */
            @Override
            @NotNull
            public Object postProcessAfterInitialization(@NotNull final Object bean, @NotNull final String name) {
                if (!(bean instanceof DataSource source) || bean instanceof Proxy) {
                    return bean;
                }
                final Class<?>[] api = {DataSource.class};
                return Proxy.newProxyInstance(DataSource.class.getClassLoader(), api, (proxy, method, args) -> {
                    final Object result = invoke(source, method, args);
                    return result instanceof Connection connection ? counting(connection) : result;
                });
            }
        }

        /**
         * Wraps a connection.
         *
         * @param connection the connection
         * @return one that counts the statements it makes
         */
        @NotNull
        private static Connection counting(@NotNull final Connection connection) {
            final Class<?>[] api = {Connection.class};
            final ClassLoader loader = Connection.class.getClassLoader();
            return (Connection) Proxy.newProxyInstance(loader, api, (proxy, method, args) -> {
                if (method.getName().startsWith("prepare") || method.getName().equals("createStatement")) {
                    STATEMENTS.incrementAndGet();
                }
                return invoke(connection, method, args);
            });
        }

        /**
         * Calls a method of the wrapped object and lets its own exception through.
         *
         * @param target the object
         * @param method the method
         * @param args   the arguments
         * @return the result
         * @throws Throwable what the method threw
         */
        @Nullable
        private static Object invoke(@NotNull final Object target, @NotNull final Method method,
                                     @Nullable final Object[] args) throws Throwable {
            try {
                return method.invoke(target, args);
            } catch (final InvocationTargetException failure) {
                throw failure.getCause();
            }
        }
    }

    /**
     * Types a text as an editor does, which sends it again when somebody else's change was stored at that moment.
     *
     * @param run   the run
     * @param scene the scene
     * @param slot  the slot
     * @param text  the text
     * @param shown the text shown before
     * @return {@code true}, once the text is stored
     */
    private boolean typedAtLast(@NotNull final ChaosRun run, @NotNull final String scene, @NotNull final String slot,
                                @NotNull final String text, @NotNull final String shown) {
        HttpTestClient.Answer answer = this.type(this.olga, scene, slot, text, shown);
        for (int attempt = 0; attempt < 30 && answer.status() == 409; attempt++) {
            answer = this.type(this.olga, scene, slot, text, shown);
        }
        if (answer.status() != 200) {
            throw run.failure("The text " + text + " was refused: " + answer.status() + " " + answer.body());
        }
        return true;
    }

    /**
     * Tells whether a line has a row, also while the project has no table yet.
     *
     * @param scene the scene
     * @param slot  the slot
     * @return {@code true} if somebody's text of the line is stored
     */
    private boolean hasRow(@NotNull final String scene, @NotNull final String slot) {
        return !this.jdbc.queryForList("select id from document where project_id = :project and module_id = "
                + "'core.translation'", Map.of("project", this.projectId), UUID.class).isEmpty()
                && this.rows(scene).containsKey(slot);
    }

    /**
     * Checks that the table is in step with the scene and holds the texts.
     *
     * @param run   the run
     * @param scene the scene
     * @param texts the texts by slot
     */
    private void check(@NotNull final ChaosRun run, @NotNull final String scene,
                       @NotNull final Map<String, String> texts) {
        final List<String> differences = this.differences(scene);
        run.require(differences.isEmpty(), () -> String.join("; ", differences));
        final Map<String, String> held = new TreeMap<>();
        this.rows(scene).forEach((slot, row) -> held.put(slot, row.text()));
        run.require(held.equals(new TreeMap<>(texts)), () -> "The table holds " + held + ", not " + texts);
    }
}
