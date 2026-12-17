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

package de.splatgames.parison.npc.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.PartChoice;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.cast.Activity;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.cast.Role;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.expression.Expression;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.ExpressionRef;
import de.splatgames.parison.npc.api.reference.PartRef;
import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.BodyType;
import de.splatgames.parison.npc.api.rig.Part;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.rig.Slot;
import de.splatgames.parison.npc.api.schedule.NoPlanOutcome;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.api.social.Birthday;
import de.splatgames.parison.npc.api.social.GiftPreference;
import de.splatgames.parison.npc.api.social.Social;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.assertj.core.groups.Tuple;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests of the NPC API's records: what each constructor accepts, rejects and copies, and the wire form of the
 * references.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NpcRecordsTest {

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
     * A sprite sheet.
     */
    @NotNull
    private static final AssetRef SHEET = AssetRef.of(UUID.fromString("00000000-0000-4000-8000-000000000001"));

    /**
     * A record of another module that stores every reference of the NPC API.
     *
     * @param character  a character
     * @param archetype  an archetype
     * @param rig        a rig
     * @param part       a part
     * @param activity   an activity
     * @param expression an expression
     * @param plan       a plan
     */
    public record Everything(@NotNull CharacterRef character,
                             @NotNull ArchetypeRef archetype,
                             @NotNull RigRef rig,
                             @NotNull PartRef part,
                             @NotNull ActivityRef activity,
                             @NotNull ExpressionRef expression,
                             @NotNull PlanRef plan) {
        /**
         * The derived codec.
         */
        @NotNull
        public static final Codec<Everything> CODEC = RecordCodecs.derive(Everything.class);
    }

    /**
     * Builds a plan with one stop.
     *
     * @param id the plan's id
     * @return the plan
     */
    @NotNull
    private static Plan plan(@NotNull final String id) {
        final Stop stop = new Stop(StableIds.next(), LocationRef.of("map-1", StableIds.next()),
                new StopTime.ArriveBy(540), Optional.empty(), Optional.empty());
        return new Plan(id, "Weekdays", Condition.ALWAYS, new PlanBody.Stops(List.of(stop)));
    }

    @Test
    @DisplayName("the constants name the module, its document types and reference kinds")
    void constants() {
        assertThat(NpcApi.ID.value()).isEqualTo("core.npc");
        assertThat(List.of(NpcApi.CHARACTER.id(), NpcApi.ARCHETYPE.id(), NpcApi.RIG.id(), NpcApi.CAST.id()))
                .containsExactly("core.npc:character", "core.npc:archetype", "core.npc:rig", "core.npc:cast");
        assertThat(List.of(NpcApi.CHARACTER_KIND, NpcApi.ARCHETYPE_KIND, NpcApi.RIG_KIND, NpcApi.PART_KIND,
                NpcApi.ACTIVITY_KIND, NpcApi.EXPRESSION_KIND, NpcApi.PLAN_KIND))
                .allSatisfy(kind -> assertThat(kind.id()).startsWith("core.npc/"));
        assertThat(NpcApi.CHARACTERS.owner()).isEqualTo(NpcApi.ID);
        assertThat(NpcApi.WHEREABOUTS.owner()).isEqualTo(NpcApi.ID);
    }

    @Test
    @DisplayName("every reference is stored with its kind and target, read back, and parsed from its target")
    void references() {
        final Everything everything = new Everything(CharacterRef.of("char-1"), ArchetypeRef.of("arch-1"),
                RigRef.of("rig-1"), PartRef.of("rig-1", ID), ActivityRef.of("cast-1", ID),
                ExpressionRef.of("cast-1", OTHER_ID), PlanRef.of("char-1", ID));
        final JsonNode encoded = Everything.CODEC.encodeStart(JsonNodeOps.INSTANCE, everything).result()
                .orElseThrow();

        assertThat(References.find(Everything.CODEC, encoded).result().orElseThrow())
                .extracting(FoundReference::kind, FoundReference::target)
                .contains(
                        Tuple.tuple("core.npc/character", "char-1"),
                        Tuple.tuple("core.npc/archetype", "arch-1"),
                        Tuple.tuple("core.npc/rig", "rig-1"),
                        Tuple.tuple("core.npc/part", "rig-1#" + ID),
                        Tuple.tuple("core.npc/activity", "cast-1#" + ID),
                        Tuple.tuple("core.npc/expression", "cast-1#" + OTHER_ID),
                        Tuple.tuple("core.npc/plan", "char-1#" + ID));
        assertThat(Everything.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(everything);
        assertThat(encoded.get("character").toString()).isEqualTo("{\"character\":{\"document\":\"char-1\"}}");
        assertThat(PartRef.parse("rig-1#" + ID)).contains(everything.part());
        assertThat(PlanRef.parse("char-1#plan")).isEmpty();
        assertThat(ActivityRef.parse("cast-1")).isEmpty();
        assertThatThrownBy(() -> ExpressionRef.of("cast-1", "smile")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PartRef.of("rig#1", ID)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CharacterRef(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new RigRef(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a schedule's stop times stay within two days and its plan ids are distinct across all sets")
    void schedules() {
        final PlanSet first = new PlanSet(StableIds.next(), "Spring", Condition.ALWAYS, List.of(plan(ID)),
                NoPlanOutcome.STAY_HOME);

        assertThat(new Schedule(List.of(first)).planSets()).containsExactly(first);
        assertThat(Schedule.EMPTY.planSets()).isEmpty();
        assertThat(new StopTime.LeaveAt(2879).minute()).isEqualTo(2879);
        assertThatThrownBy(() -> new StopTime.LeaveAt(2880)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StopTime.ArriveBy(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Schedule(List.of(first, new PlanSet(StableIds.next(), "Summer",
                Condition.ALWAYS, List.of(plan(ID)), NoPlanOutcome.ABSENT))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> plan("plan-1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlanBody.Reuse(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a rig's parts go into its slots, and a look and its variants are checked")
    void rigsAndLooks() {
        final Part hat = new Part(ID, "head", "Straw hat", SHEET);
        final RigContent rig = new RigContent(32, 48, List.of(new BodyType("slim", "Slim")),
                List.of(new Slot("head", "Head")), List.of(hat));
        final Look look = new Look.Layered(RigRef.of("rig-1"), "slim",
                Map.of("head", new PartChoice(PartRef.of("rig-1", ID))), false);

        assertThat(rig.parts()).containsExactly(hat);
        assertThat(new Variant(OTHER_ID, "Winter", Condition.ALWAYS, 0, 1, look).look()).isEqualTo(look);
        assertThatThrownBy(() -> new RigContent(32, 48, List.of(), List.of(), List.of(hat)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RigContent(0, 48, List.of(), List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Slot("Head", "Head")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Variant(OTHER_ID, "Winter", Condition.ALWAYS, 0, 0, look))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Look.Sheet(RigRef.of("rig-1"), null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a cast keeps its roles, activities and expressions distinct by id and key")
    void casts() {
        final Activity fishing = new Activity(ID, "fishing", "Fishing");

        assertThat(new CastContent(List.of(new Role("shopkeeper", "Shopkeeper")), List.of(fishing),
                List.of(new Expression(OTHER_ID, "smile", "Smile"))).activities()).containsExactly(fishing);
        assertThat(CastContent.EMPTY.roles()).isEmpty();
        assertThatThrownBy(() -> new CastContent(List.of(), List.of(fishing, new Activity(OTHER_ID, "fishing",
                "Fishing again")), List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Activity("activity-1", "fishing", "Fishing"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Expression(OTHER_ID, "big-smile", "Smile"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a character keeps its key out of its former keys, copies its lists and limits its instances")
    void characters() {
        final List<String> former = new ArrayList<>(List.of("old_robin"));
        final CharacterContent robin = new CharacterContent("robin", former, Optional.empty(),
                CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.of(1));
        former.clear();

        assertThat(robin.formerKeys()).containsExactly("old_robin");
        assertThat(CharacterValues.INHERIT_ALL.name()).isEmpty();
        assertThatThrownBy(() -> new CharacterContent("robin", List.of("robin"), Optional.empty(),
                CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CharacterContent("robin", List.of(), Optional.empty(),
                CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.of(0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CharacterContent("Robin", List.of(), Optional.empty(),
                CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CharacterContent("robin", List.of(), null, CharacterValues.INHERIT_ALL,
                List.of(), Map.of(), OptionalInt.empty())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CharacterValues(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(0.0))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a social profile names a birthday and distinct gift preferences")
    void social() {
        final GiftPreference pie = new GiftPreference(ID, "pumpkin_pie", GiftPreference.Reaction.LOVE);

        assertThat(new Social(Optional.of(new Birthday("spring", 4)), true, List.of(pie)).gifts())
                .containsExactly(pie);
        assertThatThrownBy(() -> new Birthday("spring", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Social(Optional.empty(), false, List.of(pie, pie)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
