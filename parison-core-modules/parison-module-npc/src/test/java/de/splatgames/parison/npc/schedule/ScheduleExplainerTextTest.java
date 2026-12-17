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

package de.splatgames.parison.npc.schedule;

import static de.splatgames.parison.npc.schedule.ScheduleFixtures.id;
import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.check.CheckDay;
import de.splatgames.parison.npc.check.CheckDays;
import de.splatgames.parison.npc.schedule.explain.ExplainStep;
import de.splatgames.parison.npc.schedule.explain.ScheduleExplainer;
import de.splatgames.parison.npc.schedule.explain.Words;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.service.WorldService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The sentences of a day's explanation as people read them: places by their names and late walks by their true
 * reason, in English and German.
 */
class ScheduleExplainerTextTest {

    /**
     * A street of 60 cells: the bed at one end, a building at the other.
     */
    @NotNull
    private static final GridMaps.Grid STREET = new GridMaps.Grid(id(0x200), 60, 1, Set.of(), Set.of(),
            Map.of("bed", new CellPoint(0, 0), "bld_house_2", new CellPoint(59, 0), "bench", new CellPoint(30, 0),
                    "plain_lamp", new CellPoint(40, 0)));

    /**
     * A world whose day starts at 05:00.
     */
    @NotNull
    private static final World WORLD = ScheduleFixtures.world(300, ScheduleFixtures.ordered(Map.entry("spring", 2)),
            ScheduleFixtures.ordered());

    @Test
    @DisplayName("a stop at an object keyed bld_house_2 reads as House 2, never as the raw key")
    void buildingStopReadsByName() {
        final List<ExplainStep> walks = walks(List.of(stop(0x20003, "bld_house_2", 600)));

        assertThat(walks).hasSize(1);
        assertThat(walks.getFirst().text().en()).contains("Walks to House 2 (map " + STREET.id() + ")")
                .doesNotContain("bld_");
        assertThat(walks.getFirst().text().de()).contains("nach House 2 (map " + STREET.id() + ")")
                .doesNotContain("bld_");
    }

    @Test
    @DisplayName("a stop at an object without a name reads as its cell, in the right case in every sentence")
    void namelessStopReadsAsItsCell() {
        final String cell = " 30,0 (map " + STREET.id() + ")";
        final List<ExplainStep> steps = steps(List.of(stop(0x20003, "bench", 600)));
        final Words walk = only(steps, ExplainStep.Kind.WALK);
        final Words stay = steps.stream().filter(step -> step.kind() == ExplainStep.Kind.VISIT).toList().getLast()
                .text();

        assertThat(walk.en()).startsWith("Walks to cell" + cell);
        assertThat(walk.de()).endsWith(" nach Zelle" + cell + ".");
        assertThat(walk.ja()).contains("セル" + cell + "へ歩きます");
        assertThat(stay.en()).startsWith("At cell" + cell);
        assertThat(stay.de()).startsWith("Bei Zelle" + cell);
        assertThat(stay.ja()).contains("セル" + cell + "にいます");
    }

    @Test
    @DisplayName("a stop at a place that is gone reads in the right case")
    void missingStopReadsInTheRightCase() {
        final Words skipped = only(steps(List.of(new Stop(id(0x20003), STREET.at("gone"), new StopTime.ArriveBy(600),
                Optional.empty(), Optional.empty()))), ExplainStep.Kind.MISS);

        assertThat(skipped.en()).startsWith("Skips the stop at a place that no longer exists: ");
        assertThat(skipped.de()).startsWith("Lässt den Halt bei einem nicht mehr vorhandenen Ort aus: ");
    }

    @Test
    @DisplayName("a stop at an object that is no longer a place names its cell and never says it is gone")
    void unusableStopSaysSo() {
        final Words skipped = only(steps(List.of(stop(0x20003, "plain_lamp", 600))), ExplainStep.Kind.MISS);

        assertThat(skipped.en()).startsWith("Skips the stop at cell 40,0 ").endsWith("no longer a place.");
        assertThat(skipped.de()).startsWith("Lässt den Halt bei Zelle 40,0 ").endsWith("ist kein Ort mehr.");
        assertThat(skipped.ja()).contains("場所ではなくなりました");
    }

    @Test
    @DisplayName("a day without special conditions says so in the right case")
    void ordinaryDayReadsInTheRightCase() {
        final World unbound = WorldService.of(new WorldSettings(WORLD.settings().calendar(), List.of(), List.of(),
                List.of()), Extensions.none());

        final Words text = day(unbound, List.of(stop(0x20003, "bld_house_2", 600))).text();

        assertThat(text.en()).endsWith(", with ordinary conditions");
        assertThat(text.de()).endsWith(", mit gewöhnlichen Bedingungen");
        assertThat(text.ja()).endsWith("（通常の条件）");
    }

    @Test
    @DisplayName("the first walk of the day is late because it would have to leave before the day starts")
    void firstWalkLateBeforeTheDayStarts() {
        final List<ExplainStep> walks = walks(List.of(stop(0x20003, "bld_house_2", 301)));

        assertThat(walks).hasSize(1);
        assertThat(walks.getFirst().text().en()).contains("minutes later than planned",
                "leaving before the day starts at 05:00").doesNotContain("previous", " it ");
        assertThat(walks.getFirst().text().de()).contains("Minuten später als geplant",
                "Aufbruch vor dem Tagesbeginn um 05:00").doesNotContain("vorige");
    }

    @Test
    @DisplayName("a later walk is late because the previous stop is reached only when it is")
    void laterWalkLateAfterThePreviousStop() {
        final List<ExplainStep> walks = walks(List.of(stop(0x20003, "bld_house_2", 600),
                stop(0x20004, "bed", 601)));

        assertThat(walks).hasSize(2);
        assertThat(walks.getFirst().text().en()).doesNotContain("later than planned");
        assertThat(walks.get(1).text().en()).contains("minutes later than planned",
                "the previous stop is reached only at 10:00").doesNotContain("before the day starts", " it ");
        assertThat(walks.get(1).text().de()).contains("Minuten später als geplant",
                "Der vorige Halt ist erst um 10:00 erreicht");
    }

    /**
     * Returns a stop at an object of the street.
     *
     * @param number   the number its id is made from
     * @param object   the object's key
     * @param arriveBy the minute to arrive by
     * @return the stop
     */
    @NotNull
    private static Stop stop(final long number, @NotNull final String object, final int arriveBy) {
        return new Stop(id(number), STREET.at(object), new StopTime.ArriveBy(arriveBy), Optional.empty(),
                Optional.empty());
    }

    /**
     * Explains the first day of a character who lives at the bed and follows the stops, and returns its walks.
     *
     * @param stops the stops of the only plan
     * @return the walk steps, in time order
     */
    @NotNull
    private static List<ExplainStep> walks(@NotNull final List<Stop> stops) {
        return steps(stops).stream().filter(step -> step.kind() == ExplainStep.Kind.WALK).toList();
    }

    /**
     * Returns the words of the only step of a kind.
     *
     * @param steps the steps
     * @param kind  the kind
     * @return the step's words
     */
    @NotNull
    private static Words only(@NotNull final List<ExplainStep> steps, @NotNull final ExplainStep.Kind kind) {
        final List<ExplainStep> found = steps.stream().filter(step -> step.kind() == kind).toList();
        assertThat(found).hasSize(1);
        return found.getFirst().text();
    }

    /**
     * Explains the first day of a character who lives at the bed and follows the stops.
     *
     * @param stops the stops of the only plan
     * @return the day's steps, in time order
     */
    @NotNull
    private static List<ExplainStep> steps(@NotNull final List<Stop> stops) {
        return day(WORLD, stops).parts();
    }

    /**
     * Explains the first day of a character who lives at the bed and follows the stops, as one step.
     *
     * @param world the world the day belongs to
     * @param stops the stops of the only plan
     * @return the day, whose parts are its steps
     */
    @NotNull
    private static ExplainStep day(@NotNull final World world, @NotNull final List<Stop> stops) {
        final GridMaps maps = new GridMaps(List.of(STREET), List.of());
        final String mira = id(0x20000);
        final Schedule schedule = new Schedule(List.of(new PlanSet(id(0x20001), "Usual", Condition.ALWAYS,
                List.of(new Plan(id(0x20002), "Errands", Condition.ALWAYS, new PlanBody.Stops(stops))),
                NoPlanOutcome.STAY_HOME)));
        final ProjectDocuments documents = ProjectDocuments.of(List.of(ScheduleFixtures.character(mira,
                ScheduleFixtures.content("mira", Optional.empty(), Optional.of(List.of(new Home(id(0x20005),
                        Condition.ALWAYS, STREET.at("bed")))), Optional.of(schedule), Optional.empty()))));
        final CheckDay first = CheckDays.of(world).getFirst();
        return ScheduleExplainer.of(documents, world, maps).explain(mira, first.day(), first.assumptions())
                .orElseThrow();
    }
}
