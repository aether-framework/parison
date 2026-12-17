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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.dialog.api.NodeKind;
import de.splatgames.parison.dialog.api.NodeType;
import de.splatgames.parison.dialog.api.Outcome;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.service.WorldService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Conversations and a world for the tests, written short.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Talk {

    /**
     * The flags of the world, which are all off at first.
     */
    @NotNull
    public static final List<String> FLAGS = List.of("0198d0c0-0000-7000-8000-000000000001",
            "0198d0c0-0000-7000-8000-000000000002", "0198d0c0-0000-7000-8000-000000000003");

    /**
     * The variable of the world, which is 0 at first.
     */
    @NotNull
    public static final String COINS = "0198d0c0-0000-7000-8000-000000000004";

    /**
     * The world.
     */
    @NotNull
    public static final World WORLD = WorldService.of(new WorldSettings(Calendar.PLAIN, FLAGS.stream()
            .map(flag -> new FlagDeclaration(flag, "f" + FLAGS.indexOf(flag), "", false)).toList(),
            List.of(new VariableDeclaration(COINS, "coins", VariableType.INTEGER, "", new IntegerValue(0))),
            List.of()), Extensions.none());

    /**
     * A condition nobody can decide, since no module knows its term.
     */
    @NotNull
    public static final Condition MAYBE = new Condition.Term("toy.nodes/mood", Subject.THIS, Map.of());

    /**
     * A container of another module: how many ways it has, and whether each has a text.
     */
    @NotNull
    private static final NodeType<Gate> GATE = NodeType.of(PayloadType.of(ModuleId.of("toy.nodes"), "gate"), 1,
            Gate.class);

    /**
     * A node of another module that runs something only the game knows.
     */
    @NotNull
    private static final NodeType<Script> SCRIPT = NodeType.of(PayloadType.of(ModuleId.of("toy.nodes"), "script"), 1,
            Script.class);

    /**
     * A node of another module whose way is offered only while a flag the world no longer declares is on.
     */
    @NotNull
    private static final NodeType<Script> WARD = NodeType.of(PayloadType.of(ModuleId.of("toy.nodes"), "ward"), 1,
            Script.class);

    /**
     * A node of another module that turns a flag on which the world no longer declares.
     */
    @NotNull
    private static final NodeType<Script> CHARM = NodeType.of(PayloadType.of(ModuleId.of("toy.nodes"), "charm"), 1,
            Script.class);

    /**
     * The id of the document that declares the world of {@link #GONE_FLAG}, as a reference holds it.
     */
    @NotNull
    private static final String GONE_WORLD = "0198d0c0-0000-7000-8000-0000000000cc";

    /**
     * The id of a flag the world does not declare.
     */
    @NotNull
    public static final String GONE_FLAG = "0198d0c0-0000-7000-8000-0000000000dd";

    /**
     * A node of a module that is switched off.
     */
    @NotNull
    private static final NodeType<Script> GONE = NodeType.of(PayloadType.of(ModuleId.of("toy.gone"), "script"), 1,
            Script.class);

    /**
     * The kinds of nodes other modules add. A gate with a negative number of ways throws.
     */
    @NotNull
    public static final List<NodeKind> KINDS = List.of(
            NodeKind.of(GATE, LocalizedText.of("Gate")).fields(FieldSchema.of(
                            Field.of("ways", LocalizedText.of("Ways"), FieldType.INT),
                            Field.of("spoken", LocalizedText.of("Spoken"), FieldType.BOOL)))
                    .texts(gate -> gate.spoken() ? IntStream.range(0, gate.ways()).mapToObj(way ->
                            TextSlot.builder("w" + way).maxLength(20).build()).toList() : List.of())
                    .contains(Talk::ways),
            NodeKind.of(SCRIPT, LocalizedText.of("Script")).fields(FieldSchema.of(
                            Field.of("name", LocalizedText.of("Name"), FieldType.TEXT)))
                    .changesUnknown(LocalizedText.of("Runs a script")),
            NodeKind.of(WARD, LocalizedText.of("Ward")).fields(FieldSchema.of(
                            Field.of("name", LocalizedText.of("Name"), FieldType.TEXT)))
                    .contains(List.of(Outcome.of("open").when(new Condition.Term(Terms.FLAG, Subject.THIS,
                            Map.of(Terms.FLAG_PARAM, goneFlag()))))),
            NodeKind.of(CHARM, LocalizedText.of("Charm")).fields(FieldSchema.of(
                            Field.of("name", LocalizedText.of("Name"), FieldType.TEXT)))
                    .changes(charm -> List.of(Effect.flag(FlagRef.of(GONE_WORLD, GONE_FLAG), true))));

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Talk() {
    }

    /**
     * Returns a reference to a flag the world does not declare, as a condition holds it.
     *
     * @return the reference
     */
    @NotNull
    private static ObjectNode goneFlag() {
        final ObjectNode reference = JsonNodeFactory.instance.objectNode().put("flag", GONE_FLAG);
        reference.putObject("world").put("document", GONE_WORLD);
        return reference;
    }

    /**
     * Returns the ways of a gate.
     *
     * @param gate the gate
     * @return the ways, the first of which turns the third flag on
     */
    @NotNull
    private static List<Outcome> ways(@NotNull final Gate gate) {
        if (gate.ways() < 0) {
            throw new IllegalStateException("broken on purpose");
        }
        return IntStream.range(0, gate.ways()).mapToObj(way -> {
            final Outcome outcome = Outcome.of("w" + way).title(LocalizedText.of("Way " + way,
                    Map.of("de", "Weg " + way)));
            final Outcome changing = way == 0 ? outcome.changes(List.of(set(2, true))) : outcome;
            return gate.spoken() ? changing.text("w" + way) : changing;
        }).toList();
    }

    /**
     * Returns a conversation.
     *
     * @param nodes its nodes
     * @return the conversation
     */
    @NotNull
    public static DialogDocument dialog(@NotNull final DialogNode... nodes) {
        return dialog(List.of(nodes));
    }

    /**
     * Returns a conversation nobody takes part in.
     *
     * @param nodes its nodes
     * @return the conversation
     */
    @NotNull
    public static DialogDocument dialog(@NotNull final List<DialogNode> nodes) {
        return new DialogDocument("talk", Optional.empty(), List.of(), List.of(), nodes, Map.of());
    }

    /**
     * Returns a line.
     *
     * @param id its id
     * @return the node
     */
    @NotNull
    public static DialogNode line(@NotNull final String id) {
        return DialogNode.of(id, new NodeBody.Said(Line.builder().build()));
    }

    /**
     * Returns a choice.
     *
     * @param id      its id
     * @param answers its answers
     * @return the node
     */
    @NotNull
    public static DialogNode choice(@NotNull final String id, @NotNull final Answer... answers) {
        return DialogNode.of(id, new NodeBody.Asked(Choice.builder().answers(List.of(answers)).build()));
    }

    /**
     * Returns an answer that is always offered.
     *
     * @param id its id
     * @return the answer
     */
    @NotNull
    public static Answer answer(@NotNull final String id) {
        return Answer.builder(id).build();
    }

    /**
     * Returns an answer with a condition.
     *
     * @param id   its id
     * @param when its condition
     * @return the answer
     */
    @NotNull
    public static Answer answer(@NotNull final String id, @NotNull final Condition when) {
        return Answer.builder(id).when(when).build();
    }

    /**
     * Returns an answer that can be given only once.
     *
     * @param id its id
     * @return the answer
     */
    @NotNull
    public static Answer once(@NotNull final String id) {
        return Answer.builder(id).once(true).build();
    }

    /**
     * Returns an if.
     *
     * @param id   its id
     * @param when its condition
     * @return the node
     */
    @NotNull
    public static DialogNode when(@NotNull final String id, @NotNull final Condition when) {
        return DialogNode.of(id, new NodeBody.IfBlock(when));
    }

    /**
     * Returns a node that changes something.
     *
     * @param id      its id
     * @param effects what it changes
     * @return the node
     */
    @NotNull
    public static DialogNode changes(@NotNull final String id, @NotNull final Effect... effects) {
        return DialogNode.of(id, new NodeBody.Changes(List.of(effects)));
    }

    /**
     * Returns a jump.
     *
     * @param id     its id
     * @param target the id of the node it leads to
     * @return the node
     */
    @NotNull
    public static DialogNode jump(@NotNull final String id, @NotNull final String target) {
        return DialogNode.of(id, new NodeBody.Jump(target));
    }

    /**
     * Returns a call of a scene.
     *
     * @param id its id
     * @return the node
     */
    @NotNull
    public static DialogNode call(@NotNull final String id) {
        return DialogNode.of(id, new NodeBody.Calls(DocumentRef.of("0198d0c0-0000-7000-8000-0000000000aa"), true));
    }

    /**
     * Returns an end.
     *
     * @param id its id
     * @return the node
     */
    @NotNull
    public static DialogNode end(@NotNull final String id) {
        return DialogNode.of(id, new NodeBody.End());
    }

    /**
     * Returns a container of another module.
     *
     * @param id     its id
     * @param ways   how many ways it has; a negative number makes its module throw
     * @param spoken whether each way has a text
     * @return the node
     */
    @NotNull
    public static DialogNode gate(@NotNull final String id, final int ways, final boolean spoken) {
        return DialogNode.of(id, new NodeBody.Added(GATE.node(new Gate(ways, spoken))));
    }

    /**
     * Returns a node of another module whose changes only the game knows.
     *
     * @param id its id
     * @return the node
     */
    @NotNull
    public static DialogNode script(@NotNull final String id) {
        return DialogNode.of(id, new NodeBody.Added(SCRIPT.node(new Script("thunder"))));
    }

    /**
     * Returns a node of another module whose way is offered only while a deleted flag is on.
     *
     * @param id its id
     * @return the node
     */
    @NotNull
    public static DialogNode ward(@NotNull final String id) {
        return DialogNode.of(id, new NodeBody.Added(WARD.node(new Script("ward"))));
    }

    /**
     * Returns a node of another module that turns a deleted flag on.
     *
     * @param id its id
     * @return the node
     */
    @NotNull
    public static DialogNode charm(@NotNull final String id) {
        return DialogNode.of(id, new NodeBody.Added(CHARM.node(new Script("charm"))));
    }

    /**
     * Returns a node of a module that is switched off.
     *
     * @param id its id
     * @return the node
     */
    @NotNull
    public static DialogNode gone(@NotNull final String id) {
        return DialogNode.of(id, new NodeBody.Added(GONE.node(new Script("thunder"))));
    }

    /**
     * Returns a node of a newer Parison.
     *
     * @param id its id
     * @return the node
     */
    @NotNull
    public static DialogNode unknown(@NotNull final String id) {
        final ObjectNode raw = JsonNodeFactory.instance.objectNode().put("kind", "dream").put("depth", 3);
        return DialogNode.of(id, new NodeBody.Unknown(raw));
    }

    /**
     * Returns a condition that asks for a flag.
     *
     * @param flag the number of the flag
     * @return the condition
     */
    @NotNull
    public static Condition is(final int flag) {
        return Terms.flag(FlagRef.of("world", FLAGS.get(flag)));
    }

    /**
     * Returns a change of a flag.
     *
     * @param flag  the number of the flag
     * @param value whether it is on afterwards
     * @return the change
     */
    @NotNull
    public static Effect set(final int flag, final boolean value) {
        return Effect.flag(FlagRef.of("world", FLAGS.get(flag)), value);
    }

    /**
     * Returns a change that adds to the coins.
     *
     * @param coins how many more
     * @return the change
     */
    @NotNull
    public static Effect earn(final int coins) {
        return Effect.variable(VariableRef.of("world", COINS), Effect.Change.ADD, new IntegerValue(coins));
    }

    /**
     * Returns where a node lies.
     *
     * @param node    the id of the node around it
     * @param outcome the way
     * @return the place
     */
    @NotNull
    public static Within in(@NotNull final String node, @NotNull final String outcome) {
        return Within.of(node, outcome);
    }

    /**
     * Returns the outline of a conversation.
     *
     * @param dialog the conversation
     * @return its nodes with their places
     */
    @NotNull
    public static Outline outline(@NotNull final DialogDocument dialog) {
        return Outline.of(dialog, KnownNodes.of(() -> KINDS));
    }

    /**
     * Plays a conversation from its start.
     *
     * @param dialog the conversation
     * @param picks  what is picked, each as {@code node:way}
     * @return how far it got
     */
    @NotNull
    static DialogWalk.Walked play(@NotNull final DialogDocument dialog, @NotNull final String... picks) {
        return play(dialog, Optional.empty(), picks(picks));
    }

    /**
     * Plays a conversation.
     *
     * @param dialog the conversation
     * @param from   the node to start at, or empty for the first one
     * @param picks  what is picked
     * @return how far it got
     */
    @NotNull
    static DialogWalk.Walked play(@NotNull final DialogDocument dialog, @NotNull final Optional<String> from,
                                  @NotNull final List<PlayRequest.Pick> picks) {
        return DialogWalk.of(new Play(outline(dialog), WORLD, start(), from, picks, () -> {
            // Nobody leaves.
        }));
    }

    /**
     * Returns the world as a game begins.
     *
     * @return the moment
     */
    @NotNull
    static WorldMoment start() {
        return WorldMoment.of(new GameTime(0, WORLD.start().minute()), WORLD.start());
    }

    /**
     * Reads what is picked.
     *
     * @param picks each as {@code node:way}
     * @return the picks
     */
    @NotNull
    static List<PlayRequest.Pick> picks(@NotNull final String... picks) {
        final List<PlayRequest.Pick> read = new ArrayList<>();
        for (final String pick : picks) {
            final int colon = pick.indexOf(':');
            read.add(new PlayRequest.Pick(pick.substring(0, colon), pick.substring(colon + 1)));
        }
        return read;
    }

    /**
     * What a gate holds.
     *
     * @param ways   how many ways it has
     * @param spoken whether each has a text
     */
    public record Gate(int ways, boolean spoken) {
    }

    /**
     * What a script holds.
     *
     * @param name its name
     */
    public record Script(@NotNull String name) {
    }
}
