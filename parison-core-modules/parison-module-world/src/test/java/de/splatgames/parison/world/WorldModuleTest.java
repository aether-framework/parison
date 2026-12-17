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

package de.splatgames.parison.world;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PassageKind;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.data.RecordSchemas;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.calendar.Period;
import de.splatgames.parison.world.api.calendar.PeriodKind;
import de.splatgames.parison.world.api.calendar.Weekday;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.evaluation.EvaluateRequest;
import de.splatgames.parison.world.api.evaluation.EvaluateResult;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.VariantSource;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.document.WorldCheck;
import de.splatgames.parison.world.map.WorldOnMaps;
import de.splatgames.parison.world.service.WorldService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests of the World module's declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorldModuleTest {

    @Test
    @DisplayName("the module declares its id, version, names and icon, and builds on the maps")
    void declaresItself() {
        final ModuleDefinition definition = ModuleTester.of(WorldModule.class).definition();

        assertThat(definition.id()).isEqualTo(WorldApi.ID);
        assertThat(definition.version().toString()).isEqualTo("0.1.0");
        assertThat(definition.displayName()).isEqualTo("World");
        assertThat(definition.localizedDescription()).isPresent();
        assertThat(definition.icon()).contains("globe");
        assertThat(definition.dependencies()).extracting(ModuleDependency::module).containsExactly(MapApi.ID);
        assertThat(definition.dependencyReason(MapApi.ID)).hasValueSatisfying(reason -> {
            assertThat(reason.text()).isEqualTo("for doors and stairs that lead from one map to another");
            assertThat(reason.translations()).containsOnlyKeys("de", "ja");
        });
    }

    private static final String FESTIVAL = StableIds.next();
    private static final String GOLD = StableIds.next();

    /**
     * A world with a late day, seasons, one flag, one variable and two bindings.
     */
    private static final WorldSettings RICH = new WorldSettings(
            new Calendar(new DayWindow(300, 1740), List.of(new Weekday("sun", "Sun"), new Weekday("moon", "Moon")),
                    PeriodKind.SEASONS, List.of(new Period("spring", "Spring", 30), new Period("summer", "Summer",
                    30))),
            List.of(new FlagDeclaration(FESTIVAL, "festival", "The harvest festival runs", false)),
            List.of(new VariableDeclaration(GOLD, "gold", VariableType.INTEGER, "", new VariableValue.IntegerValue(3))),
            List.of(new VariantBinding("season", VariantSource.PERIOD, Optional.empty()),
                    new VariantBinding("fest", VariantSource.FLAG, Optional.of(FESTIVAL))));

    @Test
    @DisplayName("the world settings are one document per project that starts as a plain day")
    void onePerProject() {
        final ModuleDefinition definition = ModuleTester.of(WorldModule.class).definition();
        final DocumentDefinition<?> world = definition.documents().stream()
                .filter(document -> document.type().equals(WorldApi.WORLD)).findFirst().orElseThrow();

        assertThat(world.onePerProject()).isTrue();
        assertThat(world.newContent()).isEqualTo(WorldSettings.EMPTY);
        assertThat(WorldSettings.EMPTY.calendar()).isEqualTo(Calendar.PLAIN);
        assertThat(Calendar.PLAIN.day()).isEqualTo(DayWindow.WHOLE_DAY);
        assertThat(Calendar.PLAIN.periods()).isEmpty();
        assertThat(definition.services()).anyMatch(service -> service.ref().equals(WorldApi.WORLD_SERVICE));
        assertThat(definition.actions()).anyMatch(action -> action.ref().equals(WorldApi.EVALUATE));
    }

    @Test
    @DisplayName("the evaluate action reads the project's world and explains its answer")
    void evaluateAction() {
        final ProjectDocument<WorldSettings> world = new ProjectDocument<>(WorldApi.WORLD, "world-1", "World", RICH);
        final Condition festival = Terms.flag(FlagRef.of("world-1", FESTIVAL));

        final ActionRunResult<EvaluateResult> result = ModuleTester.of(WorldModule.class).action(WorldApi.EVALUATE)
                .documents(world)
                .run(EvaluateRequest.of(new Condition.Not(festival)));

        assertThat(result.failed()).isFalse();
        assertThat(result.requireOutput().explanation().truth()).isEqualTo(Truth.TRUE);
        assertThat(result.requireOutput().explanation().parts()).hasSize(1);
        final ActionRunResult<EvaluateResult> running = ModuleTester.of(WorldModule.class)
                .action(WorldApi.EVALUATE).documents(world)
                .run(new EvaluateRequest(festival, Optional.of(new GameTime(40, 600)), Map.of(FESTIVAL, true),
                        Map.of(), Map.of()));
        assertThat(running.requireOutput().explanation().truth()).isEqualTo(Truth.TRUE);
        final ActionRunResult<EvaluateResult> summer = ModuleTester.of(WorldModule.class)
                .action(WorldApi.EVALUATE).documents(world)
                .run(new EvaluateRequest(Terms.periods("summer"), Optional.of(new GameTime(40, 600)), Map.of(),
                        Map.of(), Map.of()));
        assertThat(summer.requireOutput().explanation().truth()).isEqualTo(Truth.TRUE);
        final ActionRunResult<EvaluateResult> plain = ModuleTester.of(WorldModule.class).action(WorldApi.EVALUATE)
                .run(EvaluateRequest.of(festival));
        assertThat(plain.requireOutput().explanation().truth()).isEqualTo(Truth.UNKNOWN);
    }

    @Test
    @DisplayName("with the maps present the world contributes a passage kind that leads to a place")
    void passageKind() {
        final IntegrationOutcome outcome = ModuleTester.of(WorldModule.class).integrate(new ModulePresence(MapApi.ID,
                SemanticVersion.parse("0.1.0"), "Maps", List.of(MapApi.OBJECT_KINDS, MapApi.PASSAGES)));

        assertThat(outcome.failure()).isEmpty();
        final List<ObjectKind> kinds = new ArrayList<>();
        final List<PassageKind> passages = new ArrayList<>();
        for (final Contributed<?> contribution : outcome.contributions()) {
            if (contribution.point().equals(MapApi.OBJECT_KINDS)) {
                kinds.add((ObjectKind) contribution.extension());
            } else if (contribution.point().equals(MapApi.PASSAGES)) {
                passages.add((PassageKind) contribution.extension());
            }
        }
        assertThat(kinds).extracting(ObjectKind::name).containsExactly(WorldOnMaps.PASSAGE);
        assertThat(kinds.getFirst().icon()).isEqualTo("door-open");
        // The switch says that the way back needs nothing at the other end, so nobody links that end by hand.
        assertThat(kinds.getFirst().schema().field(WorldOnMaps.TWO_WAY).flatMap(field -> field.description()))
                .hasValueSatisfying(text -> {
                    assertThat(text.text()).contains("needs no passage of its own");
                    assertThat(text.in("de")).contains("braucht keinen eigenen Durchgang");
                    assertThat(text.in("ja")).isNotEqualTo(text.text());
                });
        assertThat(passages).as("routes may cross maps through the passage objects")
                .containsExactly(new PassageKind(WorldApi.ID + ":" + WorldOnMaps.PASSAGE, WorldOnMaps.TARGET, true)
                        .withTwoWayProperty(WorldOnMaps.TWO_WAY));
    }

    @Test
    @DisplayName("the check names an undeclared flag binding, an unknown input binding and a missing description")
    void checks() {
        final WorldSettings settings = new WorldSettings(Calendar.PLAIN, RICH.flags(), RICH.variables(),
                List.of(new VariantBinding("fest", VariantSource.FLAG, Optional.of(StableIds.next())),
                        new VariantBinding("weather", VariantSource.INPUT, Optional.of("acme.weather/weather"))));
        final ProjectDocument<WorldSettings> document = new ProjectDocument<>(WorldApi.WORLD, "world-1", "World",
                settings);
        final World world = WorldService.of(settings, Extensions.none());

        final List<Problem> problems = new ArrayList<>();
        new WorldCheck().check(document, new Context(document, world, problems));

        assertThat(problems).extracting(Problem::code)
                .containsExactlyInAnyOrder("unknown-flag", "unknown-input", "missing-description");
        assertThat(problems).filteredOn(problem -> problem.code().equals("missing-description"))
                .extracting(problem -> problem.place().path().toString()).singleElement().asString()
                .contains(GOLD);
    }

    @Test
    @DisplayName("the stored form of a version 1 world stays readable and writes back unchanged")
    void golden() throws IOException {
        final Codec<WorldSettings> codec = RecordCodecs.derive(WorldSettings.class);
        final String text;
        try (InputStream in = Objects.requireNonNull(WorldModuleTest.class.getResourceAsStream(
                "/golden/world-v1.json"), "golden")) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        final JsonMapper mapper = JsonMapper.builder().build();
        final JsonNode stored = mapper.readTree(text);

        final DataResult<WorldSettings> parsed = codec.parse(JsonNodeOps.INSTANCE, stored);

        assertThat(parsed.error()).isEmpty();
        final WorldSettings settings = parsed.result().orElseThrow();

        assertThat(settings.calendar().day()).isEqualTo(new DayWindow(300, 1740));
        assertThat(settings.flags()).hasSize(1);
        assertThat(settings.variables()).hasSize(2);
        assertThat(settings.bindings()).hasSize(2);
        final JsonNode written = codec.encodeStart(JsonNodeOps.INSTANCE, settings).result().orElseThrow();
        assertThat(mapper.readTree(written.toString())).isEqualTo(stored);
    }

    @Test
    @DisplayName("the evaluate action's input and output can be described as JSON Schema")
    void schemas() {
        final JsonNode request = RecordSchemas.derive(EvaluateRequest.class);

        assertThat(request.get("properties").get("condition").get("$id").asString())
                .isEqualTo("urn:parison:core.world:condition");
        assertThat(request.get("required").toString()).contains("condition");
        assertThat(RecordSchemas.derive(EvaluateResult.class).toString()).contains("explanation");
    }

    /**
     * A check context over one world document that offers one world service and collects the problems.
     */
    private static final class Context implements CheckContext {

        /**
         * The checked document.
         */
        private final ProjectDocument<WorldSettings> document;

        /**
         * The world service offered.
         */
        private final World world;

        /**
         * The problems reported.
         */
        private final List<Problem> problems;

        /**
         * Creates the context.
         *
         * @param document the checked document
         * @param world    the world service offered
         * @param problems the problems reported
         */
        Context(@NotNull final ProjectDocument<WorldSettings> document, @NotNull final World world,
                @NotNull final List<Problem> problems) {
            this.document = document;
            this.world = world;
            this.problems = problems;
        }

        /**
         * Names the project.
         *
         * @return the project id
         */
        @NotNull
        @Override
        public String project() {
            return "project-1";
        }

        /**
         * Offers the checked document.
         *
         * @return the documents
         */
        @NotNull
        @Override
        public ProjectDocuments documents() {
            return ProjectDocuments.of(List.of(this.document));
        }

        /**
         * Offers the world service.
         *
         * @return the services
         */
        @NotNull
        @Override
        public Services services() {
            return new OneService(this.world);
        }

        /**
         * Collects a problem.
         *
         * @param problem the problem
         */
        @Override
        public void report(@NotNull final Problem problem) {
            this.problems.add(problem);
        }
    }

    /**
     * Services that offer only the world.
     */
    private static final class OneService implements Services {

        /**
         * The world.
         */
        private final World world;

        /**
         * Creates the services.
         *
         * @param world the world
         */
        OneService(@NotNull final World world) {
            this.world = world;
        }

        /**
         * Finds the world service.
         *
         * @param <S>   the service type
         * @param ref   the service asked for
         * @param range the versions accepted
         * @return the world for the world service, else nothing
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public <S> Optional<S> find(@NotNull final ServiceRef<S> ref, @NotNull final String range) {
            return ref.equals(WorldApi.WORLD_SERVICE) ? Optional.of((S) this.world) : Optional.empty();
        }
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("the module declares its license and copyright")
    void declaresItsLicense() {
        final de.splatgames.parison.module.api.legal.ModuleLegal legal =
                de.splatgames.parison.module.api.ModuleDefinition.of(new WorldModule()).legal().orElseThrow();

        org.assertj.core.api.Assertions.assertThat(legal.license()).contains("Apache-2.0");
        org.assertj.core.api.Assertions.assertThat(legal.copyright())
                .contains("2026 Splatgames.de Software and Contributors");
    }
}
