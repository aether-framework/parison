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

package de.splatgames.parison.world.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.Period;
import de.splatgames.parison.world.api.calendar.PeriodKind;
import de.splatgames.parison.world.api.calendar.Weekday;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.extension.CalendarPreset;
import de.splatgames.parison.world.api.extension.SituationInput;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.VariantSource;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests of the World API's records: what each constructor accepts, rejects and copies, and the wire form of the
 * references.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorldRecordsTest {

    /**
     * A stable id.
     */
    @NotNull
    private static final String ID = StableIds.next();

    /**
     * Another stable id.
     */
    @NotNull
    private static final String OTHER_ID = StableIds.next();

    /**
     * A record of another module that stores a flag reference.
     *
     * @param flag the flag
     */
    public record Gate(@NotNull FlagRef flag) {
        /**
         * The derived codec.
         */
        @NotNull
        public static final Codec<Gate> CODEC = RecordCodecs.derive(Gate.class);
    }

    @Test
    @DisplayName("the constants name the module, its document type, kinds, extension points and service")
    void constants() {
        assertThat(WorldApi.ID.value()).isEqualTo("core.world");
        assertThat(WorldApi.WORLD.id()).isEqualTo("core.world:world");
        assertThat(WorldApi.FLAG_KIND.id()).isEqualTo("core.world/flag");
        assertThat(WorldApi.VARIABLE_KIND.id()).isEqualTo("core.world/variable");
        assertThat(List.of(WorldApi.CONDITION_TERMS, WorldApi.SITUATION_INPUTS, WorldApi.CALENDAR_PRESETS))
                .allSatisfy(point -> assertThat(point.owner()).isEqualTo(WorldApi.ID));
        assertThat(WorldApi.WORLD_SERVICE.type()).isEqualTo(World.class);
    }

    @Test
    @DisplayName("a day window may run past midnight but never longer than a day")
    void dayWindow() {
        assertThat(new DayWindow(300, 1740).contains(1500)).isTrue();
        assertThat(new DayWindow(300, 1740).contains(1740)).isFalse();
        assertThat(DayWindow.WHOLE_DAY.end()).isEqualTo(1440);
        assertThatThrownBy(() -> new DayWindow(-1, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DayWindow(1440, 1500)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DayWindow(300, 300)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DayWindow(300, 1741)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a calendar has a weekday, distinct keys, and copies its lists")
    void calendar() {
        final List<Period> periods = new java.util.ArrayList<>(List.of(new Period("spring", "Spring", 28),
                new Period("summer", "Summer", 28)));
        final Calendar calendar = new Calendar(new DayWindow(360, 1560), Calendar.PLAIN.weekdays(),
                PeriodKind.SEASONS, periods);
        periods.clear();

        assertThat(calendar.periods()).hasSize(2);
        assertThat(calendar.daysPerYear()).isEqualTo(56);
        assertThat(Calendar.PLAIN.weekdays()).extracting(Weekday::key).startsWith("monday").hasSize(7);
        assertThat(Calendar.PLAIN.daysPerYear()).isZero();
        assertThatThrownBy(() -> new Calendar(DayWindow.WHOLE_DAY, List.of(), PeriodKind.MONTHS, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Calendar(DayWindow.WHOLE_DAY, List.of(new Weekday("day", "Day"),
                new Weekday("day", "Day again")), PeriodKind.MONTHS, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Weekday("Monday", "Monday")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Weekday("monday", " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Period("spring", "Spring", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Calendar(null, List.of(), PeriodKind.SEASONS, List.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("presets and situation inputs carry valid names and an initial choice among their choices")
    void contributions() {
        final LocalizedText weather = LocalizedText.of("Weather", Map.of());
        final Map<String, LocalizedText> choices = new LinkedHashMap<>();
        choices.put("clear", LocalizedText.of("Clear", Map.of()));
        choices.put("rain", LocalizedText.of("Rain", Map.of()));
        final SituationInput input = new SituationInput("weather", weather, choices, "clear");
        choices.clear();

        assertThat(input.choices()).containsOnlyKeys("clear", "rain");
        assertThat(new CalendarPreset("four-seasons", weather, Calendar.PLAIN).calendar()).isEqualTo(Calendar.PLAIN);
        assertThatThrownBy(() -> new SituationInput("weather", weather, Map.of(), "clear"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SituationInput("weather", weather, Map.of("rain", weather), "clear"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SituationInput("Weather", weather, Map.of("rain", weather), "rain"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CalendarPreset("four seasons", weather, Calendar.PLAIN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a calendar without a clock rate runs at the default; a stated rate is positive and finite")
    void clockRate() {
        final Codec<Calendar> codec = RecordCodecs.derive(Calendar.class);
        final JsonNode plain = codec.encodeStart(JsonNodeOps.INSTANCE, Calendar.PLAIN).result().orElseThrow();
        final Calendar slow = new Calendar(DayWindow.WHOLE_DAY, Calendar.PLAIN.weekdays(), PeriodKind.SEASONS,
                List.of(), Optional.of(1.0));
        final JsonNode written = codec.encodeStart(JsonNodeOps.INSTANCE, slow).result().orElseThrow();

        assertThat(Calendar.PLAIN.secondsPerMinute()).isEmpty();
        assertThat(Calendar.PLAIN.secondsPerGameMinute()).isEqualTo(Calendar.DEFAULT_SECONDS_PER_MINUTE);
        assertThat(slow.secondsPerGameMinute()).isEqualTo(1.0);
        assertThat(plain.has("secondsPerMinute")).isFalse();
        assertThat(written.get("secondsPerMinute").asDouble()).isEqualTo(1.0);
        assertThat(codec.parse(JsonNodeOps.INSTANCE, written).result()).contains(slow);
        for (final double wrong : new double[] {0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY,
                Calendar.MAX_SECONDS_PER_MINUTE + 1}) {
            assertThatThrownBy(() -> new Calendar(DayWindow.WHOLE_DAY, Calendar.PLAIN.weekdays(),
                    PeriodKind.SEASONS, List.of(), Optional.of(wrong)))
                    .as("rate %s", wrong).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("a preset carries the variant bindings it brings, one per dimension, and none by default")
    void presetBindings() {
        final LocalizedText title = LocalizedText.of("Farm", Map.of());
        final VariantBinding season = new VariantBinding("season", VariantSource.PERIOD, Optional.empty());
        final VariantBinding weather = new VariantBinding("weather", VariantSource.INPUT,
                Optional.of("core.glazz2d/weather"));
        final List<VariantBinding> bindings = new ArrayList<>(List.of(season, weather));
        final CalendarPreset preset = new CalendarPreset("farm", title, Calendar.PLAIN, bindings);
        bindings.clear();

        assertThat(new CalendarPreset("farm", title, Calendar.PLAIN).bindings()).isEmpty();
        assertThat(preset.bindings()).containsExactly(season, weather);
        assertThatThrownBy(() -> new CalendarPreset("farm", title, Calendar.PLAIN, List.of(season,
                new VariantBinding("season", VariantSource.WEEKDAY, Optional.empty()))))
                .isInstanceOf(IllegalArgumentException.class);
        final Codec<CalendarPreset> codec = RecordCodecs.derive(CalendarPreset.class);
        final JsonNode described = codec.encodeStart(JsonNodeOps.INSTANCE, preset).result().orElseThrow();
        assertThat(described.get("bindings")).hasSize(2);
        assertThat(codec.parse(JsonNodeOps.INSTANCE, described).result()).contains(preset);
    }

    @Test
    @DisplayName("a condition term names <module>/<name> and keeps deep copies of its parameters")
    void conditions() {
        final ObjectNode param = JsonNodeFactory.instance.objectNode().put("season", "winter");
        final Map<String, JsonNode> params = new HashMap<>();
        params.put("is", param);
        final Condition.Term term = new Condition.Term("core.world/season", Subject.HERE, params);
        param.put("season", "summer");
        params.clear();

        assertThat(term.params().get("is").get("season").asString()).isEqualTo("winter");
        assertThat(new Condition.Not(new Condition.Any(List.of(term, Condition.ALWAYS))).condition())
                .isInstanceOf(Condition.Any.class);
        assertThat(new Subject.Named(DocumentRef.of("char-1")).character().id()).isEqualTo("char-1");
        assertThat(Condition.Term.isValidId("core.world/season")).isTrue();
        assertThat(Condition.Term.isValidId("season")).isFalse();
        assertThat(Condition.Term.isValidId("core.world/")).isFalse();
        assertThatThrownBy(() -> new Condition.Term("season", Subject.THIS, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Condition.Term("core.world/season", Subject.THIS, Map.of("", param)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Condition.All(java.util.Arrays.asList(term, null)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Subject.Named(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("flags and variables are named by stable ids and game keys, and a start value matches its type")
    void declarations() {
        final FlagDeclaration flag = new FlagDeclaration(ID, "met_mayor", "", false);
        final VariableDeclaration days = new VariableDeclaration(OTHER_ID, "days_since_storm", VariableType.INTEGER,
                "Days since the storm", new VariableValue.IntegerValue(0));

        assertThat(new WorldSettings(Calendar.PLAIN, List.of(flag), List.of(days)).variables()).containsExactly(days);
        assertThat(WorldSettings.EMPTY.flags()).isEmpty();
        assertThatThrownBy(() -> new FlagDeclaration("flag-1", "met_mayor", "", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FlagDeclaration(ID, "met-mayor", "", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VariableDeclaration(OTHER_ID, "days", VariableType.TEXT, "",
                new VariableValue.IntegerValue(0))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VariableValue.DecimalValue(Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorldSettings(Calendar.PLAIN, List.of(flag), List.of(new VariableDeclaration(
                ID, "other", VariableType.TEXT, "", new VariableValue.TextValue("")))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorldSettings(Calendar.PLAIN, List.of(flag, new FlagDeclaration(OTHER_ID,
                "met_mayor", "", true)), List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a flag reference is stored with its marks, read back, and parsed from its target")
    void flagReferences() {
        final Gate gate = new Gate(FlagRef.of("world-1", ID));
        final JsonNode encoded = Gate.CODEC.encodeStart(JsonNodeOps.INSTANCE, gate).result().orElseThrow();

        assertThat(References.find(Gate.CODEC, encoded).result().orElseThrow())
                .extracting(FoundReference::kind, FoundReference::target)
                .contains(org.assertj.core.groups.Tuple.tuple("core.world/flag", "world-1#" + ID));
        assertThat(Gate.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(gate);
        assertThat(FlagRef.parse("world-1#" + ID)).contains(gate.flag());
        assertThat(VariableRef.parse("world-1#" + ID).map(VariableRef::target)).contains("world-1#" + ID);
        assertThat(FlagRef.parse("world-1#flag")).isEmpty();
        assertThat(FlagRef.parse("#" + ID)).isEmpty();
        assertThat(FlagRef.parse("world-1")).isEmpty();
        assertThatThrownBy(() -> FlagRef.of("world-1", "flag")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FlagRef.of("world#1", ID)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FlagRef(null, ID)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a situation checks its time and keys and copies its maps")
    void situation() {
        final Map<String, Boolean> flags = new HashMap<>(Map.of(ID, true));
        final Situation situation = new Situation(1500, "monday", Optional.of("spring"), 3, flags, Map.of(),
                Map.of("core.glazz2d/weather", "rain"));
        flags.clear();

        assertThat(situation.flags()).containsEntry(ID, true);
        assertThatThrownBy(() -> new Situation(2880, "monday", Optional.empty(), 1, Map.of(), Map.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Situation(0, "Monday", Optional.empty(), 1, Map.of(), Map.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Situation(0, "monday", Optional.empty(), 0, Map.of(), Map.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Situation(0, "monday", Optional.empty(), 1, Map.of("", true), Map.of(),
                Map.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
