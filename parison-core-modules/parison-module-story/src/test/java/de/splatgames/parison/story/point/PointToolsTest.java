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

package de.splatgames.parison.story.point;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.story.StoryModule;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.agent.ReadVersions;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.AddPoints;
import de.splatgames.parison.story.api.agent.AddPoints.NewPoint;
import de.splatgames.parison.story.api.agent.AddedPoints;
import de.splatgames.parison.story.api.agent.ChangeArc;
import de.splatgames.parison.story.api.agent.ChangedArc;
import de.splatgames.parison.story.api.agent.OrderPoints;
import de.splatgames.parison.story.api.agent.OrderedPoints;
import de.splatgames.parison.story.api.agent.StoryAgents;
import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.arc.StoryRole;
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.story.SlotState;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StorySlot;
import de.splatgames.parison.story.api.story.StoryThread;
import de.splatgames.parison.story.point.PointRanks.Placed;
import de.splatgames.parison.story.point.PointRanks.Ranked;
import de.splatgames.parison.world.WorldModule;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The tools agents write the story with: points are added and moved as the board adds and moves them, an arc is begun
 * or changed field by field, every refusal writes nothing, and a seeded run of all three against a model keeps the
 * order, the ranks and the story's own checks right.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PointToolsTest {

    /**
     * The tester of the module.
     */
    @NotNull
    private static final ModuleTester STORY = ModuleTester.of(StoryModule.class).reading(NpcModule.class)
            .reading(WorldModule.class);

    /**
     * The codes of findings no tool may cause.
     */
    @NotNull
    private static final Set<String> BROKEN = Set.of("slot-gone", "thread-gone", "arc-person-gone");

    /**
     * A rank between two ranks sorts strictly between them, also for neighbors that differ only far back.
     */
    @Test
    @DisplayName("a rank between two ranks sorts between them")
    void between() {
        final Random random = new Random(7);
        for (int run = 0; run < 2_000; run++) {
            final String one = rank(random);
            final String two = rank(random);
            if (one.equals(two)) {
                continue;
            }
            final String low = one.compareTo(two) < 0 ? one : two;
            final String high = one.compareTo(two) < 0 ? two : one;
            try {
                final String middle = PointRanks.between(low, high);
                assertThat(middle).as(low + " .. " + high).isGreaterThan(low).isLessThan(high);
            } catch (final IllegalArgumentException none) {
                assertThat(high).as(low + " .. " + high).isEqualTo(low + "0".repeat(high.length() - low.length()));
            }
            if (high.chars().anyMatch(digit -> digit != '0')) {
                assertThat(PointRanks.between(null, high)).isLessThan(high);
            }
            assertThat(PointRanks.between(low, null)).isGreaterThan(low);
            final List<String> many = PointRanks.between(low, PointRanks.after(high), 5);
            for (int at = 1; at < many.size(); at++) {
                assertThat(many.get(at)).isGreaterThan(many.get(at - 1));
            }
        }
        assertThat(PointRanks.between(null, null)).isEqualTo(PointContent.FIRST_RANK);
    }

    /**
     * Several ranks between two split around the middle rank as the story editor splits them, so a board and an agent
     * that add the same points give them the same ranks.
     */
    @Test
    @DisplayName("several ranks split around the middle as the editor splits them")
    void splitsLikeTheEditor() {
        final String middle = PointRanks.between(null, null);
        assertThat(PointRanks.between(null, null, 2)).hasSize(2).last().isEqualTo(middle);
        assertThat(PointRanks.between(null, null, 4).get(2)).isEqualTo(middle);
        assertThat(PointRanks.between(null, null, 3).get(1)).isEqualTo(middle);
        assertThat(PointRanks.between(null, null, 1)).containsExactly(middle);
    }

    /**
     * New points between two points with the same rank spread the later ones out behind them, keeping the order.
     */
    @Test
    @DisplayName("points between equal ranks spread the ties out")
    void ties() {
        final List<Ranked> order = List.of(new Ranked("a", "V"), new Ranked("b", "V"), new Ranked("c", "V"),
                new Ranked("d", "X"));
        final Placed placed = PointRanks.place(order, 1, 2);
        final List<Ranked> after = new ArrayList<>();
        after.add(new Ranked("a", "V"));
        after.add(new Ranked("n1", placed.ranks().get(0)));
        after.add(new Ranked("n2", placed.ranks().get(1)));
        after.add(new Ranked("b", placed.moved().get("b")));
        after.add(new Ranked("c", placed.moved().get("c")));
        after.add(new Ranked("d", "X"));
        assertThat(after.stream().sorted(PointRanks.ORDER).map(Ranked::id).toList())
                .containsExactly("a", "n1", "n2", "b", "c", "d");
    }

    /**
     * Two neighbors with no rank between them give every point a fresh rank, in the same order.
     */
    @Test
    @DisplayName("a crowded spot ranks every point afresh in the same order")
    void crowded() {
        final List<Ranked> order = List.of(new Ranked("a", "V"), new Ranked("b", "V0"));
        final Placed placed = PointRanks.place(order, 1, 1);
        final List<Ranked> after = List.of(new Ranked("a", placed.moved().getOrDefault("a", "V")),
                new Ranked("n", placed.ranks().getFirst()), new Ranked("b", placed.moved().getOrDefault("b", "V0")));
        assertThat(after.stream().sorted(PointRanks.ORDER).map(Ranked::id).toList()).containsExactly("a", "n", "b");
    }

    /**
     * Points come at the spot asked for, in the order given, as ideas that fill the slot given.
     */
    @Test
    @DisplayName("points are added at the spot asked for")
    void adds() {
        final StoryProject project = project();
        final ToolRunResult<AddedPoints> first = STORY.tool(StoryAgents.POINTS_ADD).documents(docs(project))
                .services(project.services()).call(new AddPoints(List.of(point("Dawn", "s1"), point("Noon", null)),
                        Optional.of("start"), Optional.empty()));
        final List<String> ids = first.requireOutput().ids();
        assertThat(ids).hasSize(2);
        final PointContent dawn = first.applied().document(StoryApi.POINT, ids.getFirst());
        assertThat(dawn.title()).isEqualTo("Dawn");
        assertThat(dawn.slotId()).isEqualTo("s1");
        assertThat(dawn.state()).isEqualTo(Agreement.IDEA);
        final List<String> order = order(first, ids);
        assertThat(order).containsExactly(ids.get(0), ids.get(1), "p1", "p2");

        final ToolRunResult<AddedPoints> middle = STORY.tool(StoryAgents.POINTS_ADD).documents(docs(project))
                .services(project.services()).call(new AddPoints(List.of(point("Dusk", null)), Optional.of("p1"),
                        Optional.empty()));
        assertThat(order(middle, middle.requireOutput().ids()))
                .containsExactly("p1", middle.requireOutput().ids().getFirst(), "p2");
    }

    /**
     * Points move together, in the order given, and the others keep their ranks.
     */
    @Test
    @DisplayName("points move together to the spot asked for")
    void orders() {
        final StoryProject project = project();
        final ToolRunResult<OrderedPoints> moved = STORY.tool(StoryAgents.POINTS_MOVE).documents(docs(project))
                .services(project.services()).call(new OrderPoints(order(project), List.of("p2", "p1"),
                        Optional.of("start")));
        assertThat(moved.requireOutput().order()).containsExactly("p2", "p1");
        final List<ProjectDocument<PointContent>> stored = List.of(
                new ProjectDocument<>(StoryApi.POINT, "p1", "p1", moved.applied().document(StoryApi.POINT, "p1")),
                new ProjectDocument<>(StoryApi.POINT, "p2", "p2", moved.applied().document(StoryApi.POINT, "p2")));
        assertThat(moved.requireOutput().version()).isEqualTo(ReadVersions.order(stored));
        final PointContent p1 = moved.applied().document(StoryApi.POINT, "p1");
        final PointContent p2 = moved.applied().document(StoryApi.POINT, "p2");
        assertThat(p2.rank()).isLessThan(p1.rank());
    }

    /**
     * A character without an arc gets one with the fields given; one with an arc has only the given fields changed.
     */
    @Test
    @DisplayName("an arc is begun for a character without one and changed for one with it")
    void arcs() {
        final StoryProject project = project();
        final ToolRunResult<ChangedArc> begun = STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(project))
                .services(project.services()).call(new ChangeArc("tomas", Optional.empty(),
                        Optional.of("opposition"), Optional.of("the map"), Optional.empty(), Optional.empty(),
                        Optional.empty(),
                        Optional.empty(), Optional.empty()));
        assertThat(begun.requireOutput().begun()).isTrue();
        final ArcContent made = begun.applied().document(StoryApi.ARC, begun.requireOutput().arc());
        assertThat(made.character()).contains(CharacterRef.of("tomas"));
        assertThat(made.role()).isEqualTo(StoryRole.OPPOSITION);
        assertThat(made.want()).isEqualTo("the map");
        assertThat(begun.requireOutput().version()).isEqualTo(ReadVersions.arc(made));

        final ToolRunResult<ChangedArc> changed = STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(project))
                .services(project.services()).call(new ChangeArc("mira", Optional.of(arcVersion(project)),
                        Optional.empty(), Optional.empty(), Optional.of("courage"), Optional.empty(),
                        Optional.empty(), Optional.empty(), Optional.of("")));
        final ArcContent mira = changed.applied().document(StoryApi.ARC, "a1");
        assertThat(changed.requireOutput()).isEqualTo(new ChangedArc("a1", false, 1, ReadVersions.arc(mira)));
        assertThat(mira.want()).isEqualTo("to leave");
        assertThat(mira.lack()).isEqualTo("courage");
        assertThat(mira.role()).isEqualTo(StoryRole.LEAD);
    }

    /**
     * Every rule refuses the whole call and writes nothing.
     */
    @Test
    @DisplayName("every refusal writes nothing")
    void refuses() {
        final StoryProject project = project();
        final List<ToolRunResult<?>> results = List.of(
                STORY.tool(StoryAgents.POINTS_ADD).documents(docs(project)).services(project.services())
                        .call(new AddPoints(List.of(), Optional.empty(), Optional.empty())),
                STORY.tool(StoryAgents.POINTS_ADD).documents(docs(project)).services(project.services())
                        .call(new AddPoints(List.of(point("  ", null)), Optional.empty(), Optional.empty())),
                STORY.tool(StoryAgents.POINTS_ADD).documents(docs(project)).services(project.services())
                        .call(new AddPoints(List.of(point("Ok", null), point("Bad", "gone")), Optional.empty(),
                                Optional.empty())),
                STORY.tool(StoryAgents.POINTS_ADD).documents(docs(project)).services(project.services())
                        .call(new AddPoints(List.of(point("Ok", null)), Optional.of("nobody"), Optional.empty())),
                STORY.tool(StoryAgents.POINTS_MOVE).documents(docs(project)).services(project.services())
                        .call(new OrderPoints(order(project), List.of(), Optional.empty())),
                STORY.tool(StoryAgents.POINTS_MOVE).documents(docs(project)).services(project.services())
                        .call(new OrderPoints(order(project), List.of("p1", "p1"), Optional.empty())),
                STORY.tool(StoryAgents.POINTS_MOVE).documents(docs(project)).services(project.services())
                        .call(new OrderPoints(order(project), List.of("p1", "nobody"), Optional.empty())),
                STORY.tool(StoryAgents.POINTS_MOVE).documents(docs(project)).services(project.services())
                        .call(new OrderPoints(order(project), List.of("p1"), Optional.of("p1"))),
                STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(project)).services(project.services())
                        .call(arc("nobody", "lead")),
                STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(project)).services(project.services())
                        .call(arc("mira", "villain")),
                STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(project)).services(project.services())
                        .call(arc("not an id", null)),
                STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(project)).services(project.services())
                        .call(new ChangeArc("mira", Optional.of(arcVersion(project)), Optional.of(""),
                                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                                Optional.empty(), Optional.empty())),
                STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(project)).services(project.services())
                        .call(new ChangeArc("tomas", Optional.of("0123456789abcdef"), Optional.of("ally"),
                                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                                Optional.empty(), Optional.empty())));
        for (final ToolRunResult<?> result : results) {
            assertThat(result.failed()).isTrue();
            assertThat(result.edits()).isEmpty();
        }
    }

    /**
     * An arc a person changed after the agent read it refuses the agent's change, and the person's words stay; a
     * character with an arc needs the version at all.
     */
    @Test
    @DisplayName("an arc changed since the agent read it refuses the change and keeps the person's words")
    void staleArc() {
        final StoryProject read = project();
        final String version = arcVersion(read);
        final StoryProject edited = withArc(read, "a1", "the person's own words");
        final ToolRunResult<ChangedArc> stale = STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(edited))
                .services(edited.services()).call(new ChangeArc("mira", Optional.of(version), Optional.empty(),
                        Optional.of("the agent's words"), Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.empty()));
        assertThat(stale.failed()).isTrue();
        assertThat(stale.failure()).contains("Nothing was written").contains("changed since you read it");
        assertThat(stale.edits()).isEmpty();
        assertThat(stale.applied().<ArcContent>document(StoryApi.ARC, "a1").want())
                .isEqualTo("the person's own words");

        final ToolRunResult<ChangedArc> blind = STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(edited))
                .services(edited.services()).call(arc("mira", "ally"));
        assertThat(blind.failed()).isTrue();
        assertThat(blind.failure()).contains("version");
        assertThat(blind.edits()).isEmpty();
    }

    /**
     * An order a person changed after the agent read it refuses the agent's move, and the person's order stays.
     */
    @Test
    @DisplayName("an order changed since the agent read it refuses the move and keeps the person's order")
    void staleOrder() {
        final StoryProject read = project();
        final String version = order(read);
        final StoryProject edited = withRank(read, "p1", PointRanks.between("2", null));
        final ToolRunResult<OrderedPoints> stale = STORY.tool(StoryAgents.POINTS_MOVE).documents(docs(edited))
                .services(edited.services()).call(new OrderPoints(version, List.of("p2"), Optional.empty()));
        assertThat(stale.failed()).isTrue();
        assertThat(stale.failure()).contains("Nothing was written").contains("changed since you read it");
        assertThat(stale.edits()).isEmpty();
        assertThat(stale.applied().<PointContent>document(StoryApi.POINT, "p1").rank())
                .isEqualTo(PointRanks.between("2", null));
    }

    /**
     * A character whose arc the agent does not find but the project holds, in the trash, where the agent may not read,
     * or stored meanwhile, never gets a second arc, and a hidden arc is never named.
     */
    @Test
    @DisplayName("an arc held in the trash, out of reach or stored meanwhile is never begun a second time")
    void heldElsewhere() {
        final StoryProject project = project();
        final Map<HeldElsewhere, String> said = new LinkedHashMap<>();
        for (final HeldElsewhere held : List.of(HeldElsewhere.TRASHED, HeldElsewhere.HIDDEN, HeldElsewhere.SEEN)) {
            final ToolRunResult<ChangedArc> result = STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(project))
                    .services(project.services()).elsewhere(held).call(arc("tomas", "ally"));
            assertThat(result.failed()).as(held.name()).isTrue();
            assertThat(result.edits()).as(held.name()).isEmpty();
            said.put(held, result.failure());
        }
        assertThat(said.get(HeldElsewhere.TRASHED)).contains("Nothing was written").contains("trash");
        assertThat(said.get(HeldElsewhere.SEEN)).contains("Nothing was written").contains("meanwhile");
        assertThat(said.get(HeldElsewhere.HIDDEN)).contains("Nothing was written")
                .doesNotContain("trash").doesNotContain("has an arc").doesNotContain("folder");
        final ToolRunResult<ChangedArc> free = STORY.tool(StoryAgents.ARC_CHANGE).documents(docs(project))
                .services(project.services()).elsewhere(HeldElsewhere.NOWHERE).call(arc("tomas", "ally"));
        assertThat(free.failed()).isFalse();
        assertThat(free.requireOutput().begun()).isTrue();
    }

    /**
     * Seeded runs where a person moves a point, rewrites an arc or begins one between the agent's read and its write:
     * whatever the person changed refuses the agent's write to it, writes nothing and keeps the person's change, and a
     * write to something the person did not touch goes through.
     */
    @Test
    @DisplayName("seeded person edits between an agent's read and write are never overwritten")
    void personEditsKept() {
        for (long seed = 1; seed <= 25; seed++) {
            final Random random = new Random(seed);
            final Map<String, ProjectDocument<?>> documents = new LinkedHashMap<>();
            Arrays.stream(docs(project())).forEach(document -> documents.put(document.id(), document));
            for (int turn = 0; turn < 20; turn++) {
                final String context = "seed " + seed + " turn " + turn;
                final StoryProject read = new StoryProject(List.copyOf(documents.values()), true, true, List.of());
                final String orderRead = order(read);
                final String character = random.nextBoolean() ? "mira" : "tomas";
                final Optional<String> arcRead = arcOf(read, character).map(ReadVersions::arc);
                boolean orderTouched = false;
                boolean arcTouched = false;
                final int person = random.nextInt(3);
                if (person == 1) {
                    final List<String> ids = documents.values().stream()
                            .filter(document -> document.type().equals(StoryApi.POINT)).map(ProjectDocument::id)
                            .toList();
                    final String last = PointRanks.order(points(documents)).getLast().rank();
                    final String id = ids.get(random.nextInt(ids.size()));
                    documents.put(id, withRank(read, id, PointRanks.between(last, null)).documents().stream()
                            .filter(document -> document.id().equals(id)).findFirst().orElseThrow());
                    orderTouched = true;
                } else if (person == 2) {
                    final Optional<String> arcId = documents.values().stream()
                            .filter(document -> document.type().equals(StoryApi.ARC)
                                    && ((ArcContent) document.content()).character()
                                    .filter(ref -> ref.target().equals(character)).isPresent())
                            .map(ProjectDocument::id).findFirst();
                    final String id = arcId.orElse("person-arc-" + turn);
                    final ArcContent was = arcId.map(one -> (ArcContent) documents.get(one).content())
                            .orElse(new ArcContent(Optional.of(CharacterRef.of(character)), StoryRole.ALLY, "", "",
                                    "", "", "", "", KeptFields.NONE));
                    documents.put(id, new ProjectDocument<>(StoryApi.ARC, id, "Arc", new ArcContent(was.character(),
                            was.role(), "person " + turn, was.lack(), was.flaw(), was.matters(), was.voice(),
                            was.change(), was.kept())));
                    arcTouched = true;
                }
                final StoryProject now = new StoryProject(List.copyOf(documents.values()), true, true, List.of());
                final Optional<String> keptArc = documents.values().stream()
                        .filter(document -> document.type().equals(StoryApi.ARC)
                                && ((ArcContent) document.content()).character()
                                .filter(ref -> ref.target().equals(character)).isPresent())
                        .map(ProjectDocument::id).findFirst();
                final List<String> keptOrder = PointRanks.order(points(documents)).stream().map(Ranked::id).toList();
                if (random.nextBoolean()) {
                    final List<String> ids = PointRanks.order(points(documents)).stream().map(Ranked::id).toList();
                    final String moving = ids.get(random.nextInt(ids.size()));
                    final ToolRunResult<OrderedPoints> result = STORY.tool(StoryAgents.POINTS_MOVE)
                            .documents(docs(now)).services(now.services())
                            .call(new OrderPoints(orderRead, List.of(moving), Optional.of(AddPoints.START)));
                    assertThat(result.failed()).as(context).isEqualTo(orderTouched);
                    if (orderTouched) {
                        assertThat(result.edits()).as(context).isEmpty();
                        assertThat(order(result, List.of())).as(context).isEqualTo(keptOrder);
                    }
                    refresh(documents, result);
                } else {
                    final ToolRunResult<ChangedArc> result = STORY.tool(StoryAgents.ARC_CHANGE)
                            .documents(docs(now)).services(now.services())
                            .call(new ChangeArc(character, arcRead, Optional.of("lead"), Optional.of("agent " + turn),
                                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                                    Optional.empty()));
                    assertThat(result.failed()).as(context).isEqualTo(arcTouched);
                    if (arcTouched) {
                        assertThat(result.edits()).as(context).isEmpty();
                        assertThat(result.applied().<ArcContent>document(StoryApi.ARC, keptArc.orElseThrow())
                                .want()).as(context).isEqualTo("person " + turn);
                    } else if (result.requireOutput().begun()) {
                        final String arc = result.requireOutput().arc();
                        documents.put(arc, new ProjectDocument<>(StoryApi.ARC, arc, "Arc",
                                result.applied().document(StoryApi.ARC, arc)));
                    }
                    refresh(documents, result);
                }
                final List<String> characters = documents.values().stream()
                        .filter(document -> document.type().equals(StoryApi.ARC))
                        .map(document -> ((ArcContent) document.content()).character().orElseThrow().target())
                        .toList();
                assertThat(characters).as(context).doesNotHaveDuplicates();
            }
        }
    }

    /**
     * Seeded runs of adds, moves and arc changes against a model of the order: the stored order is always the model's,
     * ranks sort strictly in that order, every arc stays with its character, one per character, and the story's own
     * checks find nothing broken.
     */
    @Test
    @DisplayName("seeded adds, moves and arc changes keep the story valid and match a model")
    void model() {
        for (long seed = 1; seed <= 25; seed++) {
            final Random random = new Random(seed);
            final Map<String, ProjectDocument<?>> documents = new LinkedHashMap<>();
            Arrays.stream(docs(project())).forEach(document -> documents.put(document.id(), document));
            final List<String> model = new ArrayList<>(List.of("p1", "p2"));
            for (int turn = 0; turn < 20; turn++) {
                final String context = "seed " + seed + " turn " + turn;
                final StoryProject now = new StoryProject(List.copyOf(documents.values()), true, true, List.of());
                final int roll = random.nextInt(3);
                if (roll == 0) {
                    final int count = 1 + random.nextInt(3);
                    final List<NewPoint> points = new ArrayList<>();
                    for (int at = 0; at < count; at++) {
                        points.add(point("Point " + turn + "." + at, random.nextBoolean() ? "s1" : null));
                    }
                    final String after = after(random, model, List.of());
                    final ToolRunResult<AddedPoints> result = STORY.tool(StoryAgents.POINTS_ADD)
                            .documents(docs(now)).services(now.services())
                            .call(new AddPoints(points, Optional.ofNullable(after), Optional.empty()));
                    assertThat(result.failed()).as(context).isFalse();
                    final List<String> ids = result.requireOutput().ids();
                    model.addAll(spot(model, after), ids);
                    ids.forEach(id -> documents.put(id, new ProjectDocument<>(StoryApi.POINT, id, id,
                            result.applied().document(StoryApi.POINT, id))));
                    refresh(documents, result);
                } else if (roll == 1) {
                    final List<String> moving = new ArrayList<>();
                    for (final String id : model) {
                        if (random.nextInt(4) == 0) {
                            moving.add(id);
                        }
                    }
                    if (moving.isEmpty()) {
                        moving.add(model.get(random.nextInt(model.size())));
                    }
                    Collections.shuffle(moving, random);
                    final String after = after(random, model, moving);
                    final ToolRunResult<OrderedPoints> result = STORY.tool(StoryAgents.POINTS_MOVE)
                            .documents(docs(now)).services(now.services())
                            .call(new OrderPoints(order(now), moving, Optional.ofNullable(after)));
                    assertThat(result.failed()).as(context).isFalse();
                    model.removeAll(moving);
                    model.addAll(spot(model, after), moving);
                    assertThat(result.requireOutput().order()).as(context).isEqualTo(model);
                    refresh(documents, result);
                } else {
                    final String character = random.nextBoolean() ? "mira" : "tomas";
                    final ToolRunResult<ChangedArc> result = STORY.tool(StoryAgents.ARC_CHANGE)
                            .documents(docs(now)).services(now.services())
                            .call(arc(now, character, StoryRole.KNOWN.get(random.nextInt(4)).key()));
                    assertThat(result.failed()).as(context).isFalse();
                    final String arc = result.requireOutput().arc();
                    if (result.requireOutput().begun()) {
                        documents.put(arc, new ProjectDocument<>(StoryApi.ARC, arc, "Arc",
                                result.applied().document(StoryApi.ARC, arc)));
                    }
                    refresh(documents, result);
                }
                final List<ProjectDocument<PointContent>> points = documents.values().stream()
                        .filter(document -> document.type().equals(StoryApi.POINT))
                        .map(document -> {
                            @SuppressWarnings("unchecked")
                            final ProjectDocument<PointContent> point = (ProjectDocument<PointContent>) document;
                            return point;
                        }).toList();
                final List<Ranked> order = PointRanks.order(points);
                assertThat(order.stream().map(Ranked::id).toList()).as(context).isEqualTo(model);
                for (int at = 1; at < order.size(); at++) {
                    assertThat(order.get(at).rank()).as(context).isGreaterThan(order.get(at - 1).rank());
                    assertThat(order.get(at).rank().length()).as(context)
                            .isLessThanOrEqualTo(PointContent.MAX_RANK_LENGTH);
                }
                final List<String> arcs = documents.values().stream()
                        .filter(document -> document.type().equals(StoryApi.ARC))
                        .map(document -> ((ArcContent) document.content()).character().orElseThrow().target())
                        .toList();
                assertThat(arcs).as(context).doesNotHaveDuplicates();
                final StoryProject after = new StoryProject(List.copyOf(documents.values()), true, true, List.of());
                assertThat(after.problems()).as(context).noneMatch(problem -> BROKEN.contains(problem.code()));
            }
        }
    }

    /**
     * Picks where points go: last, first, or after a point that does not move.
     *
     * @param random the source of choices
     * @param model  the order
     * @param moving the points that move
     * @return the point to follow, {@code start}, or {@code null} for last
     */
    @Nullable
    private static String after(@NotNull final Random random, @NotNull final List<String> model,
                                @NotNull final List<String> moving) {
        final List<String> staying = model.stream().filter(id -> !moving.contains(id)).toList();
        final int pick = random.nextInt(staying.size() + 2);
        return pick == 0 ? null : pick == 1 ? AddPoints.START : staying.get(pick - 2);
    }

    /**
     * Returns the spot in a model the points go to.
     *
     * @param model the order without the points
     * @param after the point to follow, {@code start}, or {@code null}
     * @return the index
     */
    private static int spot(@NotNull final List<String> model, @Nullable final String after) {
        return after == null ? model.size() : AddPoints.START.equals(after) ? 0 : model.indexOf(after) + 1;
    }

    /**
     * Takes what a run wrote into every document already there.
     *
     * @param documents the documents by id
     * @param result    the run
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void refresh(@NotNull final Map<String, ProjectDocument<?>> documents,
                                @NotNull final ToolRunResult<?> result) {
        documents.replaceAll((id, document) -> {
            if (document.type().equals(StoryApi.POINT) || document.type().equals(StoryApi.ARC)) {
                return new ProjectDocument(document.type(), id, document.name(),
                        result.applied().document(document.type(), DocumentRef.of(id)));
            }
            return document;
        });
    }

    /**
     * Returns the order of points after a run, among the project's points and the new ones.
     *
     * @param result the run
     * @param added  the new points
     * @return the ids in order
     */
    @NotNull
    private static List<String> order(@NotNull final ToolRunResult<?> result, @NotNull final List<String> added) {
        final List<ProjectDocument<PointContent>> points = new ArrayList<>();
        for (final String id : List.of("p1", "p2")) {
            points.add(new ProjectDocument<>(StoryApi.POINT, id, id, result.applied().document(StoryApi.POINT, id)));
        }
        added.forEach(id -> points.add(new ProjectDocument<>(StoryApi.POINT, id, id,
                result.applied().document(StoryApi.POINT, id))));
        return PointRanks.order(points).stream().map(Ranked::id).toList();
    }

    /**
     * Returns a new point.
     *
     * @param title the title
     * @param slot  the slot, or {@code null}
     * @return the point
     */
    @NotNull
    private static NewPoint point(@NotNull final String title, @Nullable final String slot) {
        return new NewPoint(title, Optional.empty(), Optional.ofNullable(slot));
    }

    /**
     * Returns an arc change that sets the role and a want.
     *
     * @param character the character
     * @param role      the role, or {@code null}
     * @return the arguments
     */
    @NotNull
    private static ChangeArc arc(@NotNull final String character, @Nullable final String role) {
        return new ChangeArc(character, Optional.empty(), Optional.ofNullable(role), Optional.of("more of " + role),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Returns an arc change that sets the role and a want, with the version of the character's arc as it is read now.
     *
     * @param project   the project as the agent reads it
     * @param character the character
     * @param role      the role
     * @return the arguments, without a version when the character has no arc
     */
    @NotNull
    private static ChangeArc arc(@NotNull final StoryProject project, @NotNull final String character,
                                 @NotNull final String role) {
        final Optional<String> version = arcOf(project, character).map(ReadVersions::arc);
        return new ChangeArc(character, version, Optional.of(role), Optional.of("more of " + role),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Returns the arc a character has in a project.
     *
     * @param project   the project
     * @param character the character
     * @return the arc, or empty if it has none
     */
    @NotNull
    private static Optional<ArcContent> arcOf(@NotNull final StoryProject project, @NotNull final String character) {
        return project.documents().stream().filter(document -> document.type().equals(StoryApi.ARC))
                .map(document -> (ArcContent) document.content())
                .filter(arc -> arc.character().filter(ref -> ref.target().equals(character)).isPresent())
                .findFirst();
    }

    /**
     * Returns the version of Mira's arc, as story_read gives it.
     *
     * @param project the project
     * @return the version
     */
    @NotNull
    private static String arcVersion(@NotNull final StoryProject project) {
        return ReadVersions.arc(arcOf(project, "mira").orElseThrow());
    }

    /**
     * Returns the version of the story order, as story_read gives it.
     *
     * @param project the project
     * @return the version
     */
    @NotNull
    private static String order(@NotNull final StoryProject project) {
        final List<ProjectDocument<PointContent>> points = new ArrayList<>();
        for (final ProjectDocument<?> document : project.documents()) {
            if (document.type().equals(StoryApi.POINT)) {
                @SuppressWarnings("unchecked")
                final ProjectDocument<PointContent> point = (ProjectDocument<PointContent>) document;
                points.add(point);
            }
        }
        return ReadVersions.order(points);
    }

    /**
     * Returns a project with a story with one slot, two points in it, Mira with an arc and Tomas without one.
     *
     * @return the project
     */
    @NotNull
    private static StoryProject project() {
        return new StoryProject(List.of(
                new ProjectDocument<>(StoryApi.STORY, "story", "Story", new StoryContent("A trader finds a map.",
                        "A harbor town", "open", "",
                        List.of(new StoryThread("main", "Main", "", "Who drew the map?", KeptFields.NONE)),
                        List.of(new StorySlot("s1", "acme-own", "She wants to leave.", SlotState.OPEN,
                                KeptFields.NONE)), Map.of(), KeptFields.NONE)),
                plain("p1", "s1", "1"), plain("p2", "", "2"),
                new ProjectDocument<>(StoryApi.ARC, "a1", "Arc", new ArcContent(
                        Optional.of(CharacterRef.of("mira")), StoryRole.LEAD, "to leave", "", "", "", "", "",
                        KeptFields.NONE)),
                new ProjectDocument<>(NpcApi.CHARACTER, "mira", "Mira",
                        StoryProject.character("mira", CharacterValues.INHERIT_ALL)),
                new ProjectDocument<>(NpcApi.CHARACTER, "tomas", "Tomas",
                        StoryProject.character("tomas", CharacterValues.INHERIT_ALL))),
                true, true, List.of());
    }

    /**
     * Returns a plain point.
     *
     * @param id   the id
     * @param slot the slot, empty for none
     * @param rank the rank
     * @return the document
     */
    @NotNull
    private static ProjectDocument<PointContent> plain(@NotNull final String id, @NotNull final String slot,
                                                       @NotNull final String rank) {
        return new ProjectDocument<>(StoryApi.POINT, id, id, new PointContent(id, "", slot, rank, List.of(),
                List.of(), List.of(), Agreement.IDEA, List.of(), List.of(), KeptFields.NONE));
    }

    /**
     * Returns the documents of a project as the tester takes them.
     *
     * @param project the project
     * @return the documents
     */
    @NotNull
    private static ProjectDocument<?>[] docs(@NotNull final StoryProject project) {
        return project.documents().toArray(new ProjectDocument<?>[0]);
    }

    /**
     * Returns the points among documents.
     *
     * @param documents the documents by id
     * @return the points
     */
    @NotNull
    private static List<ProjectDocument<PointContent>> points(
            @NotNull final Map<String, ProjectDocument<?>> documents) {
        final List<ProjectDocument<PointContent>> points = new ArrayList<>();
        for (final ProjectDocument<?> document : documents.values()) {
            if (document.type().equals(StoryApi.POINT)) {
                @SuppressWarnings("unchecked")
                final ProjectDocument<PointContent> point = (ProjectDocument<PointContent>) document;
                points.add(point);
            }
        }
        return points;
    }

    /**
     * Returns a project in which a person gave an arc another want.
     *
     * @param project the project
     * @param id      the arc
     * @param want    the new want
     * @return the project after the person's change
     */
    @NotNull
    private static StoryProject withArc(@NotNull final StoryProject project, @NotNull final String id,
                                        @NotNull final String want) {
        return new StoryProject(project.documents().stream().map(document -> {
            if (!document.id().equals(id)) {
                return document;
            }
            final ArcContent was = (ArcContent) document.content();
            return (ProjectDocument<?>) new ProjectDocument<>(StoryApi.ARC, id, document.name(), new ArcContent(
                    was.character(), was.role(), want, was.lack(), was.flaw(), was.matters(), was.voice(),
                    was.change(), was.kept()));
        }).toList(), true, true, List.of());
    }

    /**
     * Returns a project in which a person gave a point another rank.
     *
     * @param project the project
     * @param id      the point
     * @param rank    the new rank
     * @return the project after the person's change
     */
    @NotNull
    private static StoryProject withRank(@NotNull final StoryProject project, @NotNull final String id,
                                         @NotNull final String rank) {
        return new StoryProject(project.documents().stream().map(document -> {
            if (!document.id().equals(id)) {
                return document;
            }
            final PointContent was = (PointContent) document.content();
            return (ProjectDocument<?>) new ProjectDocument<>(StoryApi.POINT, id, document.name(), new PointContent(
                    was.title(), was.summary(), was.slotId(), rank, was.threads(), was.people(), was.flags(),
                    was.state(), was.notes(), was.serves(), was.kept()));
        }).toList(), true, true, List.of());
    }

    /**
     * Returns a random rank.
     *
     * @param random the source
     * @return a rank of 1 to 4 digits
     */
    @NotNull
    private static String rank(@NotNull final Random random) {
        final StringBuilder rank = new StringBuilder();
        final int length = 1 + random.nextInt(4);
        for (int at = 0; at < length; at++) {
            rank.append(PointRanks.DIGITS.charAt(random.nextInt(random.nextBoolean() ? 3 : 62)));
        }
        return rank.toString();
    }
}
