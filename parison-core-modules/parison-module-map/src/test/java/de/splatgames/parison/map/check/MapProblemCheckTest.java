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

package de.splatgames.parison.map.check;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.Severity;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.Seeds;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The bridge from a map's problems to the project's: every problem reaches the project with its severity, a code and a
 * message the project admits, on the map document.
 *
 * @author Erik Pförtner
 */
class MapProblemCheckTest {

    /**
     * The map document checked.
     */
    private static final ProjectDocument<TileMap> MAP = new ProjectDocument<>(MapApi.MAP, "m", "Village",
            TileMap.empty());

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 3L, 31L, 313L, 3_137L, 31_337L, 313_373L);
    }

    @Test
    @DisplayName("each map problem is reported once, on the map, with its severity, code and English message")
    void reportsEveryProblem() {
        final List<MapProblem> problems = List.of(
                MapProblem.of(MapProblem.Severity.ERROR, "missing-tileset", LocalizedText.of("A tileset is gone.",
                        Map.of("de", "Ein Tileset fehlt."))),
                MapProblem.of(MapProblem.Severity.WARNING, "acme-npc--spawn-", LocalizedText.of("Spawn off map.")),
                MapProblem.of(MapProblem.Severity.INFO, "note", LocalizedText.of("Just so you know.")));
        final List<Problem> reported = run(problems);

        assertThat(reported).extracting(Problem::code).containsExactly("missing-tileset", "acme-npc-spawn", "note");
        assertThat(reported).extracting(Problem::severity).containsExactly(Severity.ERROR, Severity.WARNING,
                Severity.INFO);
        assertThat(reported).extracting(Problem::message).containsExactly("A tileset is gone.", "Spawn off map.",
                "Just so you know.");
        assertThat(reported).allSatisfy(problem -> {
            assertThat(problem.place().document().id()).isEqualTo("m");
            assertThat(problem.place().path()).isEqualTo(DocumentPath.ROOT);
        });
    }

    @Test
    @DisplayName("without the map service the check reports nothing and does not fail")
    void withoutTheService() {
        final List<Problem> reported = new ArrayList<>();
        new MapProblemCheck().check(MAP, context(Optional.empty(), reported));
        assertThat(reported).isEmpty();
    }

    @Test
    @DisplayName("a message on several lines or longer than the project admits is fitted, a blank one replaced")
    void messagesAreFitted() {
        assertThat(MapProblemCheck.message("One\nTwo\r\nThree")).isEqualTo("One Two Three");
        assertThat(MapProblemCheck.message("x".repeat(Problem.MAX_MESSAGE_LENGTH + 20)))
                .hasSize(Problem.MAX_MESSAGE_LENGTH).endsWith("x\u2026");
        assertThat(MapProblemCheck.message(" \n ")).isEqualTo("The map has a problem.");
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every code and message the Map module admits becomes one the project admits, the same where it can")
    void everyCodeFits(final long seed) {
        final Random random = new Random(seed);
        final String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789-";
        final List<MapProblem> problems = new ArrayList<>();
        for (int index = 0; index < 200; index++) {
            final StringBuilder code = new StringBuilder().append((char) ('a' + random.nextInt(26)));
            for (int length = random.nextInt(64); length > 0; length--) {
                code.append(alphabet.charAt(random.nextInt(random.nextInt(4) == 0 ? alphabet.length() : 36)));
            }
            final StringBuilder message = new StringBuilder("M");
            final int longest = random.nextBoolean() ? 40 : LocalizedText.MAX_LENGTH - 1;
            for (int length = random.nextInt(longest); length > 0; length--) {
                message.append(random.nextInt(9) == 0 ? ' ' : (char) ('a' + random.nextInt(26)));
            }
            problems.add(MapProblem.of(List.of(MapProblem.Severity.ERROR, MapProblem.Severity.WARNING,
                    MapProblem.Severity.INFO).get(random.nextInt(3)), code.toString(),
                    LocalizedText.of(message.toString().strip())));
        }
        final List<Problem> reported = run(problems);
        assertThat(reported).as("seed %d", seed).hasSize(problems.size());
        for (int index = 0; index < problems.size(); index++) {
            final String code = problems.get(index).code();
            final String message = problems.get(index).message().text();
            final Problem problem = reported.get(index);
            assertThat(problem.severity().name()).isEqualTo(problems.get(index).severity().name());
            if (code.length() <= Problem.MAX_CODE_LENGTH && !code.contains("--") && !code.endsWith("-")) {
                assertThat(problem.code()).as("seed %d: a code that fits stays", seed).isEqualTo(code);
            } else {
                assertThat(code.replaceAll("-{2,}", "-")).as("seed %d: %s keeps its start", seed, code)
                        .startsWith(problem.code());
            }
            assertThat(problem.message()).as("seed %d: a message the map module admits fits", seed)
                    .isEqualTo(message);
        }
    }

    /**
     * Runs the check over the map with a service that answers the given problems.
     *
     * @param problems the problems the service answers for {@code m}
     * @return the reported problems
     */
    @NotNull
    private static List<Problem> run(@NotNull final List<MapProblem> problems) {
        final Maps maps = (Maps) Proxy.newProxyInstance(Maps.class.getClassLoader(), new Class<?>[] {Maps.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("problems") && "m".equals(arguments[0])) {
                        return problems;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final List<Problem> reported = new ArrayList<>();
        new MapProblemCheck().check(MAP, context(Optional.of(maps), reported));
        return reported;
    }

    /**
     * Makes a run's context.
     *
     * @param maps     the map service it finds, or empty
     * @param reported where the problems go
     * @return the context
     */
    @NotNull
    private static CheckContext context(@NotNull final Optional<Maps> maps, @NotNull final List<Problem> reported) {
        return new Context(new FoundServices(maps), reported);
    }

    /**
     * Services that hold the map service or nothing.
     *
     * @param maps the map service, or empty
     * @author Erik Pförtner
     */
    private record FoundServices(@NotNull Optional<Maps> maps) implements Services {

        /**
         * Finds the map service, if there is one.
         *
         * @param ref   the service
         * @param range the versions
         * @param <S>   the service's type
         * @return the service, or empty
         */
        @NotNull
        @Override
        public <S> Optional<S> find(@NotNull final ServiceRef<S> ref, @NotNull final String range) {
            return ref.equals(MapApi.MAPS) ? this.maps.map(ref.type()::cast) : Optional.empty();
        }
    }

    /**
     * A run's context over the one map.
     *
     * @param services the services
     * @param reported where the problems go
     * @author Erik Pförtner
     */
    private record Context(@NotNull Services services, @NotNull List<Problem> reported) implements CheckContext {

        /**
         * Returns the project.
         *
         * @return {@code p1}
         */
        @NotNull
        @Override
        public String project() {
            return "p1";
        }

        /**
         * Returns the map.
         *
         * @return the documents
         */
        @NotNull
        @Override
        public ProjectDocuments documents() {
            return ProjectDocuments.of(List.of(MAP));
        }

        /**
         * Keeps a problem.
         *
         * @param problem the problem
         */
        @Override
        public void report(@NotNull final Problem problem) {
            this.reported.add(problem);
        }
    }
}
