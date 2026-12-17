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

import de.splatgames.parison.dialog.DialogModule;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolRef;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What the Dialogs module offers agents: {@link #DIALOG_READ} reads the nodes of a dialog with their places, answers
 * and text slots; {@link #NODES_ADD}, {@link #NODES_MOVE} and {@link #NODES_REMOVE} add, move and remove nodes and
 * answers with the rules of the browser's editor.
 *
 * <p>Every tool that changes a dialog takes the version {@link #DIALOG_READ} gave and refuses when the dialog has
 * another version now, writing nothing. None of them writes a line of text: the words of a line or an answer live in
 * the Translation module's rows and are written with {@code document_texts_change}, under the text slots these tools
 * return.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogAgents {

    /**
     * The most parts one call adds, moves or removes.
     */
    static final int MOST_PARTS = 100;

    /**
     * Reads one dialog, {@code core.dialog.dialog_read}.
     */
    @NotNull
    public static final ToolRef<ReadDialog, OpenedDialog> DIALOG_READ = ToolRef.of(DialogModule.ID, "dialog_read", 1,
            ReadDialog.class, OpenedDialog.class);

    /**
     * Adds nodes and answers, {@code core.dialog.nodes_add}.
     */
    @NotNull
    public static final ToolRef<AddParts, ChangedDialog> NODES_ADD = ToolRef.of(DialogModule.ID, "nodes_add", 1,
            AddParts.class, ChangedDialog.class);

    /**
     * Moves nodes and answers, {@code core.dialog.nodes_move}.
     */
    @NotNull
    public static final ToolRef<MoveParts, ChangedDialog> NODES_MOVE = ToolRef.of(DialogModule.ID, "nodes_move", 1,
            MoveParts.class, ChangedDialog.class);

    /**
     * Removes nodes and answers, {@code core.dialog.nodes_remove}.
     */
    @NotNull
    public static final ToolRef<RemoveParts, ChangedDialog> NODES_REMOVE = ToolRef.of(DialogModule.ID,
            "nodes_remove", 1, RemoveParts.class, ChangedDialog.class);

    /**
     * Not instantiable.
     */
    private DialogAgents() {
    }

    /**
     * What to read.
     *
     * @param dialog the id of the dialog
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadDialog(@NotNull @ToolField("The id of the dialog; documents_read lists them") String dialog) {
    }

    /**
     * A dialog as an agent reads it.
     *
     * @param id      the id of the dialog
     * @param name    the name of its document
     * @param key     its export key; empty until its first node
     * @param version its version, to give back to a tool that changes it
     * @param cast    who takes part
     * @param nodes   its nodes in the order they are stored
     * @param kinds   the kinds of contributed nodes the switched-on modules add, each as JSON
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OpenedDialog(@NotNull @ToolField("The id of the dialog") String id,
                               @NotNull @ToolField("The name of its document") String name,
                               @NotNull @ToolField("Its export key; empty until it has its first node") String key,
                               @NotNull @ToolField("Its version, to give back to a tool that changes it")
                               String version,
                               @NotNull @ToolField("Who takes part; a line's speaker is one of these ids")
                               List<Member> cast,
                               @NotNull @ToolField("Its nodes in the order they are stored; a node with no place "
                                       + "stands at the top") List<Shown> nodes,
                               @NotNull @ToolField("The kinds of contributed nodes the modules that are turned on "
                                       + "add, each as JSON: its type, title, version, the schema of its data, its "
                                       + "texts and outcomes. A contributed node's payload is {\"$payload\":type,"
                                       + "\"version\":version,\"data\":{...}}") List<String> kinds) {
    }

    /**
     * Someone who takes part in a dialog.
     *
     * @param id     the id a line names as its speaker
     * @param player whether it is the player
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Member(@NotNull @ToolField("The id a line names as its speaker") String id,
                         @ToolField("Whether it is the player, who says the answers") boolean player) {
    }

    /**
     * A place inside a node.
     *
     * @param node    the id of the node that holds the place
     * @param outcome the way of that node: an answer id of a choice, or then or otherwise of a condition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record At(@NotNull @ToolField("The id of the node that holds the place: a choice or a condition")
                     String node,
                     @NotNull @ToolField("The way of that node: an answer id of a choice, or then or otherwise of a "
                             + "condition") String outcome) {
    }

    /**
     * A node as an agent reads it.
     *
     * @param id      the id of the node
     * @param kind    its kind: line, choice, if, change, jump, call, end, contributed, or unknown
     * @param in      where it stands; empty at the top
     * @param name    the name the author gave it
     * @param speaker who says a line
     * @param target  the node a jump leads to
     * @param answers the answer ids of a choice, in their order
     * @param payload for another module's node: the type of its payload
     * @param ways    the places it holds nodes in, in their order: the answers of a choice, then and otherwise of a
     *                condition, the outcomes of another module's node
     * @param held    whether nothing new may go into it, because no switched-on module can read it
     * @param slots   the names of its texts, to write with document_texts_change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Shown(@NotNull @ToolField("The id of the node") String id,
                        @NotNull @ToolField("Its kind: line, choice, if, change, jump, call, end, contributed, or "
                                + "unknown when it cannot be read") String kind,
                        @NotNull @ToolField("Where it stands; left out at the top") Optional<At> in,
                        @NotNull @ToolField("The name the author gave it") Optional<String> name,
                        @NotNull @ToolField("Who says a line: an id of the cast") Optional<String> speaker,
                        @NotNull @ToolField("The node a jump leads to") Optional<String> target,
                        @NotNull @ToolField("The answer ids of a choice, in their order") List<String> answers,
                        @NotNull @ToolField("For a contributed node: the type of its payload, one of the kinds")
                        Optional<String> payload,
                        @NotNull @ToolField("The ways it holds nodes in, the outcome of an in: answer ids of a "
                                + "choice, then and otherwise of an if, the outcomes of a contributed node")
                        List<String> ways,
                        @ToolField("true when no module that is turned on can read it, so nothing new may go in it")
                        boolean held,
                        @NotNull @ToolField("The names of its texts: n.<node> for a line, n.<node>.a.<answer> for "
                                + "an answer, n.<node>.x.<name> for a contributed node; write them with "
                                + "document_texts_change") List<String> slots) {
    }

    /**
     * Nodes and answers to add.
     *
     * @param dialog  the id of the dialog
     * @param version the version dialog_read gave
     * @param parts   what to add, in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record AddParts(@NotNull @ToolField("The id of the dialog") String dialog,
                           @NotNull @ToolField("The version dialog_read gave for this dialog") String version,
                           @NotNull @ToolField(value = "What to add, in order; a part may stand in or after a part "
                                   + "added before it in the same call", maxItems = MOST_PARTS) List<NewPart> parts) {
    }

    /**
     * One node or answer to add.
     *
     * @param kind    what it is
     * @param id      its id; empty for a new one
     * @param choice  for an answer: the choice it belongs to
     * @param in      for a node: the place it goes in; empty for the top
     * @param after   the node, or for an answer the answer, it follows
     * @param first   whether it goes before every other node of its place, or answer of its choice
     * @param speaker for a line: who says it
     * @param answers for a choice: the ids of its answers
     * @param target  for a jump: the node it leads to
     * @param scene   for a call: the id of the scene it plays
     * @param waits   for a call: whether the dialog waits for the scene
     * @param fields  more fields as the dialog stores them, as a JSON object
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NewPart(@NotNull @ToolField("What it is: line, choice, if, change, jump, call, end, contributed, or "
                                  + "answer for an answer of a choice") String kind,
                          @NotNull @ToolField(value = "A name for it within this call, 1 to 36 lower-case letters, "
                                  + "digits, _ and -, so later parts of the call can stand in it, after it, or jump "
                                  + "to it; the part gets an id of its own, which the answer gives. Not the id of a "
                                  + "node the dialog has", maxLength = 36) Optional<String> id,
                          @NotNull @ToolField("For an answer: the id of the choice it belongs to")
                          Optional<String> choice,
                          @NotNull @ToolField("For a node: the place it goes in, such as an answer of a choice; leave "
                                  + "out for the top of the dialog") Optional<At> in,
                          @NotNull @ToolField("The id of the node in the same place, or for an answer the answer, it "
                                  + "follows; leave out to add it at the end") Optional<String> after,
                          @NotNull @ToolField("true to put it first in its place, or first of its choice")
                          Optional<Boolean> first,
                          @NotNull @ToolField("For a line: the id of who says it, one of the cast")
                          Optional<String> speaker,
                          @NotNull @ToolField(value = "For a choice: the ids of its answers, which it keeps; leave "
                                  + "out for two new answers", maxItems = 8) Optional<List<String>> answers,
                          @NotNull @ToolField("For a jump: the id of the node it leads to") Optional<String> target,
                          @NotNull @ToolField("For a call: the id of the scene it plays, as documents_read lists it; "
                                  + "a scene that is not there shows as a problem in problems_read")
                          Optional<String> scene,
                          @NotNull @ToolField("For a call: whether the dialog waits until the scene is over; true "
                                  + "when left out") Optional<Boolean> waits,
                          @NotNull @ToolField(value = "More fields as the dialog stores them, as one JSON object: name "
                                  + "and note for any node; line with expression and voice for a line; when for an "
                                  + "if; effects for a change; payload for a contributed node, which needs it: "
                                  + "{\"$payload\":\"<type>\",\"version\":<version>,\"data\":{...}} of a kind "
                                  + "dialog_read lists; when, once and effects for an answer. Nothing else",
                                  maxLength = 20_000)
                          Optional<String> fields) {
    }

    /**
     * Nodes and answers to move.
     *
     * @param dialog  the id of the dialog
     * @param version the version dialog_read gave
     * @param moves   what to move, in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record MoveParts(@NotNull @ToolField("The id of the dialog") String dialog,
                            @NotNull @ToolField("The version dialog_read gave for this dialog") String version,
                            @NotNull @ToolField(value = "What to move, in order", maxItems = MOST_PARTS)
                            List<MovePart> moves) {
    }

    /**
     * One node or answer to move.
     *
     * @param id     the id of the node, or of the answer when {@code choice} is given
     * @param choice for an answer: the choice it belongs to
     * @param in     for a node: the place it goes to; empty for the top
     * @param after  the node, or for an answer the answer, it follows
     * @param first  whether it goes first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record MovePart(@NotNull @ToolField("The id of the node, or of the answer when choice is given") String id,
                           @NotNull @ToolField("For an answer: the id of its choice; an answer stays in its choice")
                           Optional<String> choice,
                           @NotNull @ToolField("For a node: the place it goes to; leave out for the top of the "
                                   + "dialog") Optional<At> in,
                           @NotNull @ToolField("The id of the node in that place, or for an answer the answer, it "
                                   + "follows; leave out to put it at the end") Optional<String> after,
                           @NotNull @ToolField("true to put it first") Optional<Boolean> first) {
    }

    /**
     * Nodes and answers to remove.
     *
     * @param dialog  the id of the dialog
     * @param version the version dialog_read gave
     * @param parts   what to remove, in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RemoveParts(@NotNull @ToolField("The id of the dialog") String dialog,
                              @NotNull @ToolField("The version dialog_read gave for this dialog") String version,
                              @NotNull @ToolField(value = "What to remove, in order", maxItems = MOST_PARTS)
                              List<RemovePart> parts) {
    }

    /**
     * One node or answer to remove.
     *
     * @param id        the id of the node, or of the answer when {@code choice} is given
     * @param choice    for an answer: the choice it belongs to
     * @param keepInner whether to keep what a node holds in its place
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RemovePart(@NotNull @ToolField("The id of the node, or of the answer when choice is given")
                             String id,
                             @NotNull @ToolField("For an answer: the id of its choice; the nodes inside the answer go "
                                     + "with it") Optional<String> choice,
                             @NotNull @ToolField("For a node: true keeps what it holds, which then takes its place; "
                                     + "left out, the node goes with everything inside it")
                             Optional<Boolean> keepInner) {
    }

    /**
     * A node or answer a call added.
     *
     * @param id     its id
     * @param label  the id the agent gave it, which named it only within the call
     * @param kind   its kind, or answer
     * @param choice for an answer: its choice
     * @param slots  the names of its texts, to write with document_texts_change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Added(@NotNull @ToolField("Its id, which the dialog keeps; use it in later calls") String id,
                        @NotNull @ToolField("The id you gave it, which named it only within the call")
                        Optional<String> label,
                        @NotNull @ToolField("Its kind, or answer") String kind,
                        @NotNull @ToolField("For an answer: the id of its choice") Optional<String> choice,
                        @NotNull @ToolField("The names of its texts, to write with document_texts_change")
                        List<String> slots) {
    }

    /**
     * What a change did.
     *
     * @param version the version of the dialog once the change is stored
     * @param nodes   how many nodes the dialog has then
     * @param added   what the call added
     * @param removed the ids of the nodes the call removed, those inside included
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ChangedDialog(@NotNull @ToolField("The version of the dialog once the change is stored; if the "
                                        + "answer says the change was kept as a suggestion, the dialog keeps the "
                                        + "version you read") String version,
                                @ToolField("How many nodes the dialog has once the change is stored") int nodes,
                                @NotNull @ToolField("What the call added, with the text slots to write next")
                                List<Added> added,
                                @NotNull @ToolField("The ids of the nodes the call removed, those inside included")
                                List<String> removed) {
    }
}
