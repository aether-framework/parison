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


package de.splatgames.parison.dialog.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.DialogModule;
import de.splatgames.parison.dialog.agent.DialogAgents.AddParts;
import de.splatgames.parison.dialog.agent.DialogAgents.Added;
import de.splatgames.parison.dialog.agent.DialogAgents.At;
import de.splatgames.parison.dialog.agent.DialogAgents.ChangedDialog;
import de.splatgames.parison.dialog.agent.DialogAgents.MovePart;
import de.splatgames.parison.dialog.agent.DialogAgents.MoveParts;
import de.splatgames.parison.dialog.agent.DialogAgents.NewPart;
import de.splatgames.parison.dialog.agent.DialogAgents.OpenedDialog;
import de.splatgames.parison.dialog.agent.DialogAgents.ReadDialog;
import de.splatgames.parison.dialog.agent.DialogAgents.RemovePart;
import de.splatgames.parison.dialog.agent.DialogAgents.RemoveParts;
import de.splatgames.parison.dialog.agent.DialogAgents.Shown;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.dialog.play.TalkServices;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Participant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;

/**
 * The tools agents edit dialogs with: each adds, moves and removes by the editor's rules, refuses what the editor
 * cannot do with a message and no edit, and never leaves the dialog in a shape the check calls broken. A seeded run of
 * random changes checks that no change loses or invents a node and that every stored dialog stays sound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DialogAgentsTest {

    /**
     * The id of the dialog in the project.
     */
    private static final String ID = "0198d0c0-0000-7000-8000-00000000d1a1";

    /**
     * The stable id of the expression {@link #GLAD} names.
     */
    @NotNull
    private static final String GLAD_ID = "0198d0c0-0000-7000-8000-0000000091ad";

    /**
     * An expression of a cast, as a line's field {@code expression} holds it.
     */
    @NotNull
    private static final String GLAD = "{\"cast\":{\"document\":\"0198d0c0-0000-7000-8000-00000000ca57\"},"
            + "\"expression\":\"" + GLAD_ID + "\"}";

    /**
     * The problems that mean the dialog's structure is broken, as opposed to unwritten or unfinished.
     */
    private static final Set<String> BROKEN = Set.of("too-many-nodes", "answer-twice", "too-many-answers",
            "too-deep", "no-place", "jump-nowhere", "node-unreadable", "speaker-missing", "participant-unreadable");

    /**
     * The tester of the module.
     */
    private final ModuleTester tester = ModuleTester.of(DialogModule.class);

    /**
     * Returns the seeds of the random runs.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.rangeClosed(1, 300).toArray());
    }

    /**
     * The read shows nodes, places, answers, speakers, targets and text slots, and the version the tools ask for.
     */
    @Test
    @DisplayName("a dialog is read with its nodes, places, slots and version")
    void reads() {
        final DialogDocument dialog = dialog(Talk.choice("c", Talk.answer("yes"), Talk.answer("no")),
                Talk.line("l").within(Talk.in("c", "yes")), Talk.jump("j", "c"));
        final ToolRunResult<OpenedDialog> read = run(DialogAgents.DIALOG_READ, new ReadDialog(ID), dialog);

        final OpenedDialog opened = read.requireOutput();
        assertThat(opened.version()).isEqualTo(DialogChange.versionOf(dialog));
        assertThat(opened.cast()).extracting(DialogAgents.Member::id).containsExactly("you", "guard");
        assertThat(opened.nodes()).extracting(Shown::id).containsExactly("c", "l", "j");
        assertThat(opened.nodes().get(0).answers()).containsExactly("yes", "no");
        assertThat(opened.nodes().get(0).slots()).containsExactly("n.c.a.yes", "n.c.a.no");
        assertThat(opened.nodes().get(1).in()).contains(new At("c", "yes"));
        assertThat(opened.nodes().get(1).slots()).containsExactly("n.l");
        assertThat(opened.nodes().get(2).target()).contains("c");
    }

    /**
     * A dialog outside the person's rights is neither read nor changed.
     */
    @Test
    @DisplayName("a dialog the person may not see is not read and not changed")
    void rights() {
        final ToolRunResult<OpenedDialog> read = this.tester.tool(DialogAgents.DIALOG_READ).services(services())
                .call(new ReadDialog(ID));
        assertThat(read.failure()).contains("you may see");
        final ToolRunResult<ChangedDialog> add = this.tester.tool(DialogAgents.NODES_ADD).services(services())
                .call(new AddParts(ID, "0000", List.of(part("line").build())));
        assertThat(add.failure()).contains("you may change");
        assertThat(add.edits()).isEmpty();
    }

    /**
     * A version that is not the dialog's is refused by every tool that changes it.
     */
    @Test
    @DisplayName("a stale version is refused by every tool that changes a dialog")
    void stale() {
        final DialogDocument dialog = dialog(Talk.line("a"), Talk.line("b"));
        final ToolRunResult<ChangedDialog> add = run(DialogAgents.NODES_ADD,
                new AddParts(ID, "0000", List.of(part("line").build())), dialog);
        final ToolRunResult<ChangedDialog> move = run(DialogAgents.NODES_MOVE,
                new MoveParts(ID, "0000", List.of(move("a").first().build())), dialog);
        final ToolRunResult<ChangedDialog> remove = run(DialogAgents.NODES_REMOVE,
                new RemoveParts(ID, "0000", List.of(new RemovePart("a", Optional.empty(), Optional.empty()))),
                dialog);

        for (final ToolRunResult<ChangedDialog> result : List.of(add, move, remove)) {
            assertThat(result.failure()).contains("changed since you read it");
            assertThat(result.edits()).isEmpty();
        }
    }

    /**
     * Every kind the editor offers is added with the editor's fresh body, and the answer names the text slots.
     */
    @Test
    @DisplayName("every kind of node is added as the editor adds it, with its text slots")
    void addsEveryKind() {
        final DialogDocument dialog = dialog(Talk.line("start"));
        final ToolRunResult<ChangedDialog> result = add(dialog,
                part("line").id("hello").speaker("guard").build(),
                part("choice").id("ask").build(),
                part("if").id("check").build(),
                part("change").id("pay").build(),
                part("call").id("show").scene("0198d0c0-0000-7000-8000-00000000beef").build(),
                part("jump").id("back").target("start").build(),
                part("end").id("bye").build(),
                part("answer").id("maybe").choice("ask").build(),
                part("line").id("deep").in("check", "otherwise").build());

        final DialogDocument stored = stored(result);
        assertThat(named(result)).containsExactly("start", "hello", "ask", "check", "deep", "pay", "show", "back",
                "bye");
        final List<Added> added = result.requireOutput().added();
        assertThat(added).allSatisfy(each -> assertThat(UUID.fromString(each.id())).isNotNull());
        final String ask = idOf(result, "ask");
        assertThat(added.get(0).slots()).containsExactly("n." + idOf(result, "hello"));
        assertThat(added.get(1).slots()).hasSize(2).allMatch(slot -> slot.startsWith("n." + ask + ".a."));
        assertThat(added.get(7)).isEqualTo(new Added(added.get(7).id(), Optional.of("maybe"), "answer",
                Optional.of(ask), List.of("n." + ask + ".a." + added.get(7).id())));
        assertThat(Places.answersOf(DialogChange.encode(stored).path("nodes").path(2))).hasSize(3);
        assertThat(stored.nodes().get(4).in()).hasValueSatisfying(in -> assertThat(in.node())
                .isEqualTo(idOf(result, "check")));
        assertThat(stored.nodes().get(7).body()).isEqualTo(new NodeBody.Jump("start"));
        assertThat(result.requireOutput().version()).isEqualTo(DialogChange.versionOf(stored));
        assertThat(broken(stored)).isEmpty();
    }

    /**
     * A node goes at the end of its place, behind a sibling, or first.
     */
    @Test
    @DisplayName("a node goes to the end, behind a sibling, or first")
    void addsInOrder() {
        final DialogDocument dialog = dialog(Talk.line("a"), Talk.line("b"));
        final ToolRunResult<ChangedDialog> result = add(dialog, part("line").id("x").after("a").build(),
                part("line").id("y").first().build(), part("line").id("z").after("x").build());
        assertThat(named(result)).containsExactly("y", "a", "x", "z", "b");
    }

    /**
     * A choice and the lines in its answers are one call.
     */
    @Test
    @DisplayName("a part may stand in a part added before it in the same call")
    void addsIntoNew() {
        final ToolRunResult<ChangedDialog> result = add(dialog(), part("choice").id("c").answers("yes", "no")
                        .build(), part("line").id("y").in("c", "yes").build(),
                part("answer").id("maybe").choice("c").build(), part("line").id("m").in("c", "maybe").build(),
                part("jump").id("j").in("c", "no").target("y").build());
        final DialogDocument stored = stored(result);
        assertThat(named(result)).containsExactly("c", "y", "m", "j");
        assertThat(stored.nodes().get(2).in()).hasValueSatisfying(in -> assertThat(in.outcome())
                .isEqualTo(idOf(result, "maybe")));
        assertThat(stored.nodes().get(3).body()).isEqualTo(new NodeBody.Jump(idOf(result, "y")));
        assertThat(broken(stored)).isEmpty();
    }

    /**
     * The first node of a dialog with no key gives it the key of its name, as the editor does.
     */
    @Test
    @DisplayName("the first node gives a dialog without a key the key of its name")
    void keysFromName() {
        final DialogDocument empty = new DialogDocument("", Optional.empty(), List.of(), List.of(), List.of(),
                Map.of());
        final ToolRunResult<ChangedDialog> result = add(empty, part("line").build());
        assertThat(stored(result).key()).isEqualTo("guard_s_greeting");
        assertThat(DialogChange.keyOf("  Ärger am Tor!  ")).isEqualTo("ärger_am_tor");
    }

    /**
     * Each refusal of adding is a message and no edit.
     */
    @Test
    @DisplayName("adding refuses what the editor refuses, and writes nothing")
    void addRefuses() {
        final DialogDocument dialog = dialog(Talk.choice("c", Talk.answer("yes")), Talk.line("l"));
        assertRefused(dialog, "already has a node", part("line").id("l").build());
        assertRefused(dialog, "no place", part("line").in("c", "gone").build());
        assertRefused(dialog, "no place", part("line").in("nobody", "then").build());
        assertRefused(dialog, "does not stand", part("line").after("nobody").build());
        assertRefused(dialog, "does not take part", part("line").speaker("ghost").build());
        assertRefused(dialog, "which is no node", part("jump").target("nowhere").build());
        assertRefused(dialog, "needs the target", part("jump").build());
        assertRefused(dialog, "only a line takes speaker", part("end").speaker("guard").build());
        assertRefused(dialog, "is no kind", part("dance").build());
        assertRefused(dialog, "an id has", part("line").id("Not Valid").build());
        assertRefused(dialog, "no JSON", part("line").fields("{").build());
        assertRefused(dialog, "may not set kind", part("line").fields("{\"kind\":\"end\"}").build());
        assertRefused(dialog, "cannot be read", part("if").fields("{\"when\":17}").build());
        assertRefused(dialog, "already has an answer", part("answer").id("yes").choice("c").build());
        assertRefused(dialog, "is no choice", part("answer").choice("l").build());
        assertRefused(dialog, "either after or first", part("line").after("l").first().build());
        assertRefused(dialog, "answers of a choice need different ids", part("choice").answers("a", "a").build());
        // A good part before a refused one is not stored either: the call is all or nothing.
        assertRefused(dialog, "already has a node", part("line").id("fine").build(), part("end").id("c").build());
        assertRefused(dialog, "already has a node", part("line").id("twice").build(), part("end").id("twice")
                .build());
    }

    /**
     * The extra fields never replace what the tool's inputs build and check, so a choice keeps its checked answers,
     * a jump its target and a call its scene, and every slot the answer names is there.
     */
    @Test
    @DisplayName("the extra fields set only what the kind takes and never what the tool checks")
    void fieldsStayInBounds() {
        final DialogDocument dialog = dialog(Talk.choice("c", Talk.answer("yes")), Talk.line("l"));
        final String nine = IntStream.range(0, 9).mapToObj(index -> "{\"id\":\"a" + index + "\"}")
                .reduce((left, right) -> left + "," + right).orElseThrow();
        assertRefused(dialog, "may not set choice", part("choice").fields("{\"choice\":{\"answers\":[" + nine
                + "]}}").build());
        assertRefused(dialog, "may not set choice", part("choice").fields("{\"choice\":{\"answers\":[{\"id\":"
                + "\"x\"},{\"id\":\"x\"}]}}").build());
        assertRefused(dialog, "may not set target", part("jump").target("l").fields("{\"target\":\"nowhere\"}")
                .build());
        assertRefused(dialog, "may not set scene", part("call").scene("0198d0c0-0000-7000-8000-00000000beef")
                .fields("{\"scene\":{\"document\":\"nope\"}}").build());
        assertRefused(dialog, "may not set speaker", part("line").fields("{\"speaker\":\"guard\"}").build());
        assertRefused(dialog, "may not set when", part("line").fields("{\"when\":{\"all\":[]}}").build());
        assertRefused(dialog, "may not set payload", part("end").fields("{\"payload\":{}}").build());
        assertRefused(dialog, "may not set name", part("answer").choice("c").fields("{\"name\":\"x\"}").build());
        assertRefused(dialog, "a line takes speaker", part("line").fields("{\"line\":{\"words\":\"hi\"}}")
                .build());
        assertRefused(dialog, "names two speakers", part("line").speaker("guard")
                .fields("{\"line\":{\"speaker\":\"you\"}}").build());
        assertRefused(dialog, "does not take part", part("line").fields("{\"line\":{\"speaker\":\"ghost\"}}")
                .build());

        final ToolRunResult<ChangedDialog> result = add(dialog, part("line").id("said").fields("{\"name\":\"Hi\","
                + "\"line\":{\"speaker\":\"guard\",\"expression\":" + GLAD + "}}").build(), part("answer").id("no")
                .choice("c").fields("{\"once\":true}").build());
        final DialogDocument stored = stored(result);
        final JsonNode said = DialogChange.encode(stored).path("nodes").path(2);
        assertThat(said.path("name").stringValue()).isEqualTo("Hi");
        assertThat(said.path("line").path("speaker").stringValue()).isEqualTo("guard");
        assertThat(said.path("line").path("expression").path("expression").stringValue()).isEqualTo(GLAD_ID);
        final List<String> read = run(DialogAgents.DIALOG_READ, new ReadDialog(ID), stored).requireOutput().nodes()
                .stream().map(Shown::slots).flatMap(List::stream).toList();
        assertThat(read).as("every slot the answer names is there").containsAll(result.requireOutput().added()
                .stream().map(Added::slots).flatMap(List::stream).toList());
    }

    /**
     * A node's id is always one of its own, so a node a person removed and brings back with undo never finds its id
     * taken, and its words come back with it.
     */
    @Test
    @DisplayName("a new node never takes the id of a removed one, and undo of a removal brings everything back")
    void idsStayOwn() {
        final DialogDocument dialog = dialog(Talk.line("a"), Talk.choice("c", Talk.answer("yes"), Talk.answer("no")),
                Talk.line("y").within(Talk.in("c", "yes")));
        final ToolRunResult<ChangedDialog> removed = remove(dialog, new RemovePart("c", Optional.empty(),
                Optional.empty()));
        final DialogDocument without = stored(removed);
        final Edit.PathEdit edit = (Edit.PathEdit) removed.edits().getFirst();
        assertThat(edit.base()).as("undo writes back every node as it was")
                .isEqualTo(DialogChange.encode(dialog).path("nodes"));

        final ToolRunResult<ChangedDialog> again = add(without, part("choice").id("c").answers("yes").build(),
                part("line").id("y").in("c", "yes").build(), part("answer").id("no").choice("c").build());
        assertThat(ids(stored(again))).doesNotContain("c", "y");
        assertThat(again.requireOutput().added()).flatExtracting(Added::slots)
                .doesNotContain("n.c.a.yes", "n.c.a.no", "n.y");
    }

    /**
     * Another module's node takes nodes in the ways its module names and in no other, and one no switched-on module
     * can read takes nothing, as in the browser.
     */
    @Test
    @DisplayName("another module's node takes nodes only in its ways, and a held one takes none")
    void contributedPlaces() {
        final DialogDocument dialog = dialog(Talk.gate("g", 2, true), Talk.gone("off"), Talk.unknown("odd"),
                Talk.script("s"), Talk.line("l"));
        final ToolRunResult<ChangedDialog> added = add(dialog, part("line").in("g", "w1").build());
        assertThat(nodeOf(stored(added), added.requireOutput().added().getFirst().id()).in())
                .contains(Talk.in("g", "w1"));
        assertRefused(dialog, "no place w9", part("line").in("g", "w9").build());
        assertRefused(dialog, "no place then", part("line").in("s", "then").build());
        assertRefused(dialog, "nothing new may go into it", part("line").in("off", "then").build());
        assertRefused(dialog, "nothing new may go into it", part("line").in("odd", "then").build());
        assertMoveRefused(dialog, "no place w9", move("l").in("g", "w9").build());
        assertMoveRefused(dialog, "nothing new may go into it", move("l").in("off", "w0").build());
        assertThat(nodeOf(stored(run(DialogAgents.NODES_MOVE, new MoveParts(ID, version(dialog), List.of(move("l")
                .in("g", "w0").build())), dialog)), "l").in()).contains(Talk.in("g", "w0"));
    }

    /**
     * The read shows another module's node with its payload type, ways and texts, and lists the kinds to add; a
     * contributed node is added with its payload and its text slots.
     */
    @Test
    @DisplayName("another module's node is read and added with its payload, ways and text slots")
    void contributedNodes() {
        final DialogDocument dialog = dialog(Talk.gate("g", 2, true), Talk.gone("off"), Talk.unknown("odd"));
        final OpenedDialog opened = run(DialogAgents.DIALOG_READ, new ReadDialog(ID), dialog).requireOutput();
        final Shown gate = opened.nodes().getFirst();
        assertThat(gate.kind()).isEqualTo("contributed");
        assertThat(gate.payload()).contains("toy.nodes:gate");
        assertThat(gate.ways()).containsExactly("w0", "w1");
        assertThat(gate.held()).isFalse();
        assertThat(gate.slots()).containsExactly("n.g.x.w0", "n.g.x.w1");
        assertThat(opened.nodes().get(1).held()).isTrue();
        assertThat(opened.nodes().get(2).held()).isTrue();
        assertThat(opened.kinds()).hasSize(Talk.KINDS.size()).anyMatch(kind -> kind.contains("toy.nodes:gate"));

        final String payload = DialogChange.encode(dialog(Talk.gate("x", 3, true))).path("nodes").path(0)
                .path("payload").toString();
        final ToolRunResult<ChangedDialog> result = add(dialog, part("contributed").id("new")
                .fields("{\"payload\":" + payload + "}").build(), part("line").in("new", "w2").build());
        final String id = idOf(result, "new");
        assertThat(result.requireOutput().added().getFirst().slots()).containsExactly("n." + id + ".x.w0",
                "n." + id + ".x.w1", "n." + id + ".x.w2");
        assertThat(broken(stored(result))).as("the new nodes break nothing; only the unreadable node was there")
                .isEqualTo(broken(dialog));

        assertRefused(dialog, "needs fields with a payload", part("contributed").build());
        assertRefused(dialog, "no module that is turned on adds", part("contributed").fields("{\"payload\":"
                + DialogChange.encode(dialog(Talk.gone("x"))).path("nodes").path(0).path("payload") + "}").build());
        assertRefused(dialog, "cannot be read", part("contributed").fields("{\"payload\":{\"data\":1}}").build());
    }

    /**
     * A node that keeps what it holds hands it to its own place, and a node that stands inside itself is not
     * dissolved, as in the browser.
     */
    @Test
    @DisplayName("dissolving a nested node hands its nodes up one level, and one inside itself is refused")
    void dissolvesNested() {
        final DialogDocument dialog = dialog(Talk.when("i", Talk.MAYBE),
                Talk.choice("c", Talk.answer("yes")).within(Talk.in("i", "then")),
                Talk.line("y").within(Talk.in("c", "yes")), Talk.line("t").within(Talk.in("i", "then")));
        final DialogDocument kept = stored(remove(dialog, new RemovePart("c", Optional.empty(), Optional.of(true))));
        assertThat(ids(kept)).containsExactly("i", "y", "t");
        assertThat(kept.nodes().get(1).in()).contains(Talk.in("i", "then"));
        assertThat(broken(kept)).isEmpty();

        final DialogDocument looped = dialog(Talk.when("i", Talk.MAYBE).within(Talk.in("c", "yes")),
                Talk.choice("c", Talk.answer("yes")).within(Talk.in("i", "then")));
        final ToolRunResult<ChangedDialog> refused = remove(looped, new RemovePart("c", Optional.empty(),
                Optional.of(true)));
        assertThat(refused.failure()).contains("stands inside itself").startsWith("Nothing was written");
        assertThat(refused.edits()).isEmpty();
    }

    /**
     * Nodes stand at most as deep as the editor allows.
     */
    @Test
    @DisplayName("nodes nest as deep as the editor allows and no deeper")
    void depth() {
        final List<NewPart> chain = new ArrayList<>();
        for (int level = 0; level < 8; level++) {
            final Part each = part("if").id("i" + level);
            chain.add((level == 0 ? each : each.in("i" + (level - 1), "then")).build());
        }
        final ToolRunResult<ChangedDialog> built = add(dialog(), chain.toArray(NewPart[]::new));
        final DialogDocument deep = stored(built);
        assertThat(broken(deep)).isEmpty();
        assertRefused(deep, "more than 7", part("line").in(idOf(built, "i7"), "then").build());
        final ToolRunResult<ChangedDialog> lower = run(DialogAgents.NODES_MOVE, new MoveParts(ID, version(deep),
                List.of(move(idOf(built, "i1")).in(idOf(built, "i7"), "otherwise").build())), deep);
        assertThat(lower.failure()).contains("cannot move into");
    }

    /**
     * A choice holds at most eight answers, a dialog at most two thousand nodes.
     */
    @Test
    @DisplayName("a choice holds at most eight answers and a dialog at most 2000 nodes")
    void limits() {
        final DialogDocument eight = dialog(Talk.choice("c", IntStream.range(0, 8)
                .mapToObj(index -> Talk.answer("a" + index)).toArray(Answer[]::new)));
        assertRefused(eight, "at most 8", part("answer").choice("c").build());
        final ToolRunResult<ChangedDialog> nine = add(dialog(), part("choice")
                .answers("a", "b", "c", "d", "e", "f", "g", "h", "i").build());
        assertThat(nine.failure()).contains("the most are 8");
        assertThat(nine.edits()).isEmpty();
        final DialogDocument full = dialog(IntStream.range(0, 2000).mapToObj(index -> Talk.line("l" + index))
                .toList());
        assertRefused(full, "at most 2000", part("line").build());
    }

    /**
     * Nodes move with what they hold, answers move within their choice, and a move to where a node stands writes
     * nothing.
     */
    @Test
    @DisplayName("nodes and answers move by the editor's rules")
    void moves() {
        final DialogDocument dialog = dialog(Talk.choice("c", Talk.answer("yes"), Talk.answer("no")),
                Talk.line("y").within(Talk.in("c", "yes")), Talk.line("a"), Talk.line("b"));
        final DialogDocument moved = stored(run(DialogAgents.NODES_MOVE, new MoveParts(ID, version(dialog), List.of(
                move("a").in("c", "no").build(), move("c").after("b").build(),
                move("no").choice("c").first().build())), dialog));
        assertThat(moved.nodes().stream().filter(node -> node.in().isEmpty()).map(DialogNode::id))
                .containsExactly("b", "c");
        assertThat(moved.nodes().stream().filter(node -> node.id().equals("a")).findFirst().orElseThrow().in())
                .hasValueSatisfying(in -> assertThat(in.outcome()).isEqualTo("no"));
        assertThat(Places.answersOf(DialogChange.encode(moved).path("nodes").path(ids(moved).indexOf("c"))))
                .extracting(Places::id).containsExactly("no", "yes");
        assertThat(broken(moved)).isEmpty();

        final ToolRunResult<ChangedDialog> still = run(DialogAgents.NODES_MOVE,
                new MoveParts(ID, version(dialog), List.of(move("a").after("y").build())), dialog);
        assertThat(still.failure()).contains("does not stand");
        final ToolRunResult<ChangedDialog> same = run(DialogAgents.NODES_MOVE,
                new MoveParts(ID, version(dialog), List.of(move("b").after("a").build())), dialog);
        assertThat(same.failure()).isNull();
        assertThat(same.edits()).isEmpty();
        assertThat(same.requireOutput().version()).isEqualTo(version(dialog));
    }

    /**
     * Each refusal of moving is a message and no edit.
     */
    @Test
    @DisplayName("moving refuses what the editor refuses, and writes nothing")
    void moveRefuses() {
        final DialogDocument dialog = dialog(Talk.choice("c", Talk.answer("yes")),
                Talk.line("y").within(Talk.in("c", "yes")), Talk.line("a"));
        assertMoveRefused(dialog, "cannot move into", move("c").in("c", "yes").build());
        assertMoveRefused(dialog, "no node", move("nobody").first().build());
        assertMoveRefused(dialog, "no place", move("a").in("c", "gone").build());
        assertMoveRefused(dialog, "has no answer", move("gone").choice("c").first().build());
        assertMoveRefused(dialog, "stays in its choice", move("yes").choice("c").in("c", "yes").build());
    }

    /**
     * Nodes are removed with what they hold, or let it take their place; answers go with their nodes; a jump is never
     * left leading nowhere.
     */
    @Test
    @DisplayName("nodes and answers are removed by the editor's rules, never leaving a jump leading nowhere")
    void removes() {
        final DialogDocument dialog = dialog(Talk.line("a"), Talk.choice("c", Talk.answer("yes"), Talk.answer("no")),
                Talk.line("y").within(Talk.in("c", "yes")), Talk.line("n").within(Talk.in("c", "no")),
                Talk.line("z"));
        final ToolRunResult<ChangedDialog> whole = remove(dialog, new RemovePart("c", Optional.empty(),
                Optional.empty()));
        assertThat(ids(stored(whole))).containsExactly("a", "z");
        assertThat(whole.requireOutput().removed()).containsExactly("c", "y", "n");

        final DialogDocument kept = stored(remove(dialog, new RemovePart("c", Optional.empty(), Optional.of(true))));
        assertThat(ids(kept)).containsExactly("a", "y", "n", "z");
        assertThat(kept.nodes()).allSatisfy(node -> assertThat(node.in()).isEmpty());

        final DialogDocument answer = stored(remove(dialog, new RemovePart("no", Optional.of("c"),
                Optional.empty())));
        assertThat(ids(answer)).containsExactly("a", "c", "y", "z");
        assertThat(broken(answer)).isEmpty();

        final DialogDocument jumped = dialog(Talk.line("a"), Talk.jump("j", "a"));
        final ToolRunResult<ChangedDialog> lost = remove(jumped, new RemovePart("a", Optional.empty(),
                Optional.empty()));
        assertThat(lost.failure()).contains("which this change removes");
        assertThat(lost.edits()).isEmpty();
        assertThat(ids(stored(remove(jumped, new RemovePart("j", Optional.empty(), Optional.empty()),
                new RemovePart("a", Optional.empty(), Optional.empty()))))).isEmpty();
        final ToolRunResult<ChangedDialog> gone = remove(jumped, new RemovePart("x", Optional.empty(),
                Optional.empty()));
        assertThat(gone.failure()).contains("no node x");
    }

    /**
     * Random adds, moves and removes against a model of the ids keep every node that should stay, invent none, and
     * leave a dialog the check calls sound after every call that is stored.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random changes keep every node and leave the dialog sound")
    void staysSound(final long seed) {
        final Random random = new Random(seed);
        DialogDocument dialog = dialog();
        int counter = 0;
        for (int step = 0; step < 30; step++) {
            final List<String> before = ids(dialog);
            final ToolRunResult<ChangedDialog> result;
            final int pick = random.nextInt(10);
            if (pick < 5 || before.isEmpty()) {
                final String id = "n" + counter++;
                result = add(dialog, randomPart(random, dialog, id));
                if (result.failure() == null) {
                    final Set<String> expected = new HashSet<>(before);
                    expected.add(idOf(result, id));
                    assertThat(Set.copyOf(ids(stored(result)))).as("seed %d step %d", seed, step)
                            .isEqualTo(expected);
                }
            } else if (pick < 8) {
                final String id = before.get(random.nextInt(before.size()));
                result = run(DialogAgents.NODES_MOVE, new MoveParts(ID, version(dialog),
                        List.of(randomMove(random, dialog, id))), dialog);
                if (result.failure() == null) {
                    assertThat(Set.copyOf(ids(result.edits().isEmpty() ? dialog : stored(result))))
                            .as("seed %d step %d", seed, step).isEqualTo(Set.copyOf(before));
                }
            } else {
                final String id = before.get(random.nextInt(before.size()));
                result = remove(dialog, new RemovePart(id, Optional.empty(), Optional.of(random.nextBoolean())));
                if (result.failure() == null) {
                    final List<String> after = ids(stored(result));
                    final Set<String> expected = new HashSet<>(before);
                    result.requireOutput().removed().forEach(expected::remove);
                    assertThat(result.requireOutput().removed()).contains(id);
                    assertThat(Set.copyOf(after)).as("seed %d step %d", seed, step).isEqualTo(expected);
                }
            }
            if (result.failure() != null) {
                assertThat(result.edits()).as("seed %d step %d: %s", seed, step, result.failure()).isEmpty();
                assertThat(result.failure()).startsWith("Nothing was written");
                continue;
            }
            if (!result.edits().isEmpty()) {
                dialog = stored(result);
            }
            assertThat(broken(dialog)).as("seed %d step %d", seed, step).isEmpty();
            assertThat(result.requireOutput().version()).isEqualTo(version(dialog));
        }
    }

    /**
     * Makes up a part to add.
     *
     * @param random the source of chance
     * @param dialog the dialog
     * @param id     the id of the part
     * @return the part
     */
    @NotNull
    private static NewPart randomPart(@NotNull final Random random, @NotNull final DialogDocument dialog,
                                      @NotNull final String id) {
        final List<String> ids = ids(dialog);
        final String[] kinds = {"line", "choice", "if", "change", "jump", "end"};
        final Part part = part(kinds[random.nextInt(kinds.length)]).id(id);
        if ("jump".equals(part.kind)) {
            part.target(ids.isEmpty() ? "nowhere" : ids.get(random.nextInt(ids.size())));
        }
        randomPlace(random, dialog, part);
        return part.build();
    }

    /**
     * Makes up a move.
     *
     * @param random the source of chance
     * @param dialog the dialog
     * @param id     the node to move
     * @return the move
     */
    @NotNull
    private static MovePart randomMove(@NotNull final Random random, @NotNull final DialogDocument dialog,
                                       @NotNull final String id) {
        final Part place = part("line");
        randomPlace(random, dialog, place);
        final Moving move = move(id);
        move.in = place.in;
        move.after = place.after;
        move.first = place.first;
        return move.build();
    }

    /**
     * Picks a place: the top or a way of a choice or condition, sometimes one that is not there, and a position.
     *
     * @param random the source of chance
     * @param dialog the dialog
     * @param part   the part to place
     */
    private static void randomPlace(@NotNull final Random random, @NotNull final DialogDocument dialog,
                                    @NotNull final Part part) {
        final List<Shown> nodes = new ArrayList<>();
        final var encoded = DialogChange.encode(dialog).path("nodes");
        for (int index = 0; index < dialog.nodes().size(); index++) {
            final var json = encoded.path(index);
            final List<String> ways = Places.waysOf(json);
            if (ways != null && !ways.isEmpty()) {
                nodes.add(new Shown(Places.id(json), "", Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), ways, Optional.empty(), ways, false, List.of()));
            }
        }
        if (!nodes.isEmpty() && random.nextInt(3) > 0) {
            final Shown holder = nodes.get(random.nextInt(nodes.size()));
            final String way = random.nextInt(20) == 0 ? "gone"
                    : holder.answers().get(random.nextInt(holder.answers().size()));
            part.in(holder.id(), way);
        }
        final List<String> ids = ids(dialog);
        switch (random.nextInt(3)) {
            case 0 -> part.first();
            case 1 -> {
                if (!ids.isEmpty()) {
                    part.after(ids.get(random.nextInt(ids.size())));
                }
            }
            default -> {
                // At the end of the place.
            }
        }
    }

    /**
     * Asserts that adding is refused with a message and writes nothing.
     *
     * @param dialog the dialog
     * @param says   a part of the message
     * @param parts  the parts
     */
    private void assertRefused(@NotNull final DialogDocument dialog, @NotNull final String says,
                               @NotNull final NewPart... parts) {
        final ToolRunResult<ChangedDialog> result = add(dialog, parts);
        assertThat(result.failure()).as(says).contains(says).startsWith("Nothing was written");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Asserts that moving is refused with a message and writes nothing.
     *
     * @param dialog the dialog
     * @param says   a part of the message
     * @param moves  the moves
     */
    private void assertMoveRefused(@NotNull final DialogDocument dialog, @NotNull final String says,
                                   @NotNull final MovePart... moves) {
        final ToolRunResult<ChangedDialog> result = run(DialogAgents.NODES_MOVE,
                new MoveParts(ID, version(dialog), List.of(moves)), dialog);
        assertThat(result.failure()).as(says).contains(says).startsWith("Nothing was written");
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Adds parts to a dialog at its current version.
     *
     * @param dialog the dialog
     * @param parts  the parts
     * @return the result
     */
    @NotNull
    private ToolRunResult<ChangedDialog> add(@NotNull final DialogDocument dialog, @NotNull final NewPart... parts) {
        return run(DialogAgents.NODES_ADD, new AddParts(ID, version(dialog), List.of(parts)), dialog);
    }

    /**
     * Removes parts from a dialog at its current version.
     *
     * @param dialog the dialog
     * @param parts  the parts
     * @return the result
     */
    @NotNull
    private ToolRunResult<ChangedDialog> remove(@NotNull final DialogDocument dialog,
                                                @NotNull final RemovePart... parts) {
        return run(DialogAgents.NODES_REMOVE, new RemoveParts(ID, version(dialog), List.of(parts)), dialog);
    }

    /**
     * Runs a tool on a project that holds the dialog.
     *
     * @param ref    the tool
     * @param input  the input
     * @param dialog the dialog
     * @param <I>    the input
     * @param <O>    the output
     * @return the result
     */
    @NotNull
    private <I extends Record, O extends Record> ToolRunResult<O> run(@NotNull final ToolRef<I, O> ref,
                                                                      @NotNull final I input,
                                                                      @NotNull final DialogDocument dialog) {
        return this.tester.tool(ref).documents(new ProjectDocument<>(DialogApi.TYPE, ID, "Guard's greeting", dialog))
                .services(services()).call(input);
    }

    /**
     * Returns the services of the project.
     *
     * @return the services
     */
    @NotNull
    private static de.splatgames.parison.module.api.service.Services services() {
        return TalkServices.playing();
    }

    /**
     * Returns the dialog a tool stored, after checking that every edit was applied.
     *
     * @param result the result
     * @return the dialog
     */
    @NotNull
    private static DialogDocument stored(@NotNull final ToolRunResult<ChangedDialog> result) {
        assertThat(result.failure()).isNull();
        result.applied().assertStored();
        return DialogDocuments.of(result.applied().document(DialogApi.TYPE, ID));
    }

    /**
     * Returns the problems that mean a broken dialog.
     *
     * @param dialog the dialog
     * @return their codes and messages
     */
    @NotNull
    private List<String> broken(@NotNull final DialogDocument dialog) {
        return this.tester.checks().documents(new ProjectDocument<>(DialogApi.TYPE, ID, "Talk", dialog))
                .services(TalkServices.playing()).extensions(Extensions.from(Talk.KINDS.stream()
                        .map(kind -> Contributed.of(DialogApi.NODE_KINDS, ModuleId.of("toy.nodes"), kind)).toList()))
                .problems().stream().filter(problem -> BROKEN.contains(problem.code()))
                .map(Problem::toString).toList();
    }

    /**
     * Returns the version of a dialog.
     *
     * @param dialog the dialog
     * @return the version
     */
    @NotNull
    private static String version(@NotNull final DialogDocument dialog) {
        return DialogChange.versionOf(dialog);
    }

    /**
     * Returns the nodes a change stored, in stored order, each by the id the call gave it, or by its own id if the
     * call gave none.
     *
     * @param result the result of the change
     * @return the names
     */
    @NotNull
    private static List<String> named(@NotNull final ToolRunResult<ChangedDialog> result) {
        final Map<String, String> labels = new HashMap<>();
        result.requireOutput().added().forEach(added -> added.label().ifPresent(label -> labels.put(added.id(),
                label)));
        return ids(stored(result)).stream().map(id -> labels.getOrDefault(id, id)).toList();
    }

    /**
     * Returns the id the dialog keeps for a part the call named.
     *
     * @param result the result of the change
     * @param label  the id the call gave the part
     * @return the part's own id
     */
    @NotNull
    private static String idOf(@NotNull final ToolRunResult<ChangedDialog> result, @NotNull final String label) {
        return result.requireOutput().added().stream().filter(added -> added.label().equals(Optional.of(label)))
                .map(Added::id).findFirst().orElseThrow(() -> new AssertionError("nothing added as " + label));
    }

    /**
     * Returns a node of a dialog.
     *
     * @param dialog the dialog
     * @param id     the node's id
     * @return the node
     */
    @NotNull
    private static DialogNode nodeOf(@NotNull final DialogDocument dialog, @NotNull final String id) {
        return dialog.nodes().stream().filter(node -> node.id().equals(id)).findFirst()
                .orElseThrow(() -> new AssertionError("the dialog has no node " + id));
    }

    /**
     * Returns the ids of the nodes of a dialog in stored order.
     *
     * @param dialog the dialog
     * @return the ids
     */
    @NotNull
    private static List<String> ids(@NotNull final DialogDocument dialog) {
        return dialog.nodes().stream().map(DialogNode::id).toList();
    }

    /**
     * Returns a dialog the player and a guard take part in.
     *
     * @param nodes its nodes
     * @return the dialog
     */
    @NotNull
    private static DialogDocument dialog(@NotNull final DialogNode... nodes) {
        return dialog(List.of(nodes));
    }

    /**
     * Returns a dialog the player and a guard take part in.
     *
     * @param nodes its nodes
     * @return the dialog
     */
    @NotNull
    private static DialogDocument dialog(@NotNull final List<DialogNode> nodes) {
        return new DialogDocument("talk", Optional.empty(), List.of(Participant.player("you"),
                Participant.extra("guard", "Guard")), List.of(), nodes, Map.of());
    }

    /**
     * Starts a part to add.
     *
     * @param kind its kind
     * @return the part
     */
    @NotNull
    private static Part part(@NotNull final String kind) {
        return new Part(kind);
    }

    /**
     * Starts a move.
     *
     * @param id the node or answer
     * @return the move
     */
    @NotNull
    private static Moving move(@NotNull final String id) {
        return new Moving(id);
    }

    /**
     * A part to add, filled in step by step.
     */
    private static final class Part {

        /**
         * Its kind.
         */
        private final String kind;

        /**
         * Its id.
         */
        private Optional<String> id = Optional.empty();

        /**
         * The choice of an answer.
         */
        private Optional<String> choice = Optional.empty();

        /**
         * Its place.
         */
        private Optional<At> in = Optional.empty();

        /**
         * What it follows.
         */
        private Optional<String> after = Optional.empty();

        /**
         * Whether it goes first.
         */
        private Optional<Boolean> first = Optional.empty();

        /**
         * The speaker of a line.
         */
        private Optional<String> speaker = Optional.empty();

        /**
         * The answers of a choice.
         */
        private Optional<List<String>> answers = Optional.empty();

        /**
         * The target of a jump.
         */
        private Optional<String> target = Optional.empty();

        /**
         * The scene of a call.
         */
        private Optional<String> scene = Optional.empty();

        /**
         * Further fields.
         */
        private Optional<String> fields = Optional.empty();

        /**
         * Starts a part.
         *
         * @param kind its kind
         */
        Part(@NotNull final String kind) {
            this.kind = kind;
        }

        /**
         * Sets the id.
         *
         * @param value the id
         * @return this part
         */
        @NotNull
        Part id(@NotNull final String value) {
            this.id = Optional.of(value);
            return this;
        }

        /**
         * Sets the choice of an answer.
         *
         * @param value the choice
         * @return this part
         */
        @NotNull
        Part choice(@NotNull final String value) {
            this.choice = Optional.of(value);
            return this;
        }

        /**
         * Sets the place.
         *
         * @param node    the holder
         * @param outcome its way
         * @return this part
         */
        @NotNull
        Part in(@NotNull final String node, @NotNull final String outcome) {
            this.in = Optional.of(new At(node, outcome));
            return this;
        }

        /**
         * Sets what it follows.
         *
         * @param value the sibling
         * @return this part
         */
        @NotNull
        Part after(@NotNull final String value) {
            this.after = Optional.of(value);
            return this;
        }

        /**
         * Puts it first.
         *
         * @return this part
         */
        @NotNull
        Part first() {
            this.first = Optional.of(true);
            return this;
        }

        /**
         * Sets the speaker.
         *
         * @param value the speaker
         * @return this part
         */
        @NotNull
        Part speaker(@NotNull final String value) {
            this.speaker = Optional.of(value);
            return this;
        }

        /**
         * Sets the answers.
         *
         * @param values the answer ids
         * @return this part
         */
        @NotNull
        Part answers(@NotNull final String... values) {
            this.answers = Optional.of(List.of(values));
            return this;
        }

        /**
         * Sets the target.
         *
         * @param value the target
         * @return this part
         */
        @NotNull
        Part target(@NotNull final String value) {
            this.target = Optional.of(value);
            return this;
        }

        /**
         * Sets the scene.
         *
         * @param value the scene
         * @return this part
         */
        @NotNull
        Part scene(@NotNull final String value) {
            this.scene = Optional.of(value);
            return this;
        }

        /**
         * Sets further fields.
         *
         * @param value the JSON
         * @return this part
         */
        @NotNull
        Part fields(@NotNull final String value) {
            this.fields = Optional.of(value);
            return this;
        }

        /**
         * Returns the part.
         *
         * @return the part
         */
        @NotNull
        NewPart build() {
            return new NewPart(this.kind, this.id, this.choice, this.in, this.after, this.first, this.speaker,
                    this.answers, this.target, this.scene, Optional.empty(), this.fields);
        }
    }

    /**
     * A move, filled in step by step.
     */
    private static final class Moving {

        /**
         * The node or answer.
         */
        private final String id;

        /**
         * The choice of an answer.
         */
        private Optional<String> choice = Optional.empty();

        /**
         * The place.
         */
        private Optional<At> in = Optional.empty();

        /**
         * What it follows.
         */
        private Optional<String> after = Optional.empty();

        /**
         * Whether it goes first.
         */
        private Optional<Boolean> first = Optional.empty();

        /**
         * Starts a move.
         *
         * @param id the node or answer
         */
        Moving(@NotNull final String id) {
            this.id = id;
        }

        /**
         * Sets the choice of an answer.
         *
         * @param value the choice
         * @return this move
         */
        @NotNull
        Moving choice(@NotNull final String value) {
            this.choice = Optional.of(value);
            return this;
        }

        /**
         * Sets the place.
         *
         * @param node    the holder
         * @param outcome its way
         * @return this move
         */
        @NotNull
        Moving in(@NotNull final String node, @NotNull final String outcome) {
            this.in = Optional.of(new At(node, outcome));
            return this;
        }

        /**
         * Sets what it follows.
         *
         * @param value the sibling
         * @return this move
         */
        @NotNull
        Moving after(@NotNull final String value) {
            this.after = Optional.of(value);
            return this;
        }

        /**
         * Puts it first.
         *
         * @return this move
         */
        @NotNull
        Moving first() {
            this.first = Optional.of(true);
            return this;
        }

        /**
         * Returns the move.
         *
         * @return the move
         */
        @NotNull
        MovePart build() {
            return new MovePart(this.id, this.choice, this.in, this.after, this.first);
        }
    }
}
