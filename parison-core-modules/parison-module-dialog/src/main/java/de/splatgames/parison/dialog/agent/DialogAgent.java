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

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.tool.ToolIntent;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the tools an agent works on dialogs with: read a dialog as the tools address it, then add, move and remove
 * its nodes and answers by the editor's rules.
 *
 * <p>The host gives them what every tool that writes gets: they need the right to change dialogs, a call in suggestion
 * mode becomes a suggestion, the history names the agent, and a change is undone like one made by hand.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogAgent {

    /**
     * Not instantiable.
     */
    private DialogAgent() {
    }

    /**
     * Declares the tools.
     *
     * @param module the module's declaration
     */
    public static void declare(@NotNull final ModuleSpec module) {
        module.tool(DialogAgents.DIALOG_READ, new DialogReadTool())
                .title("Read a dialog")
                .description("Reads one dialog by id as the node tools address it: who takes part, every node in "
                        + "stored order with its id, kind (line, choice, if, change, jump, call, end, contributed) "
                        + "and place (in: the choice and answer id, or the condition and then or otherwise, that "
                        + "holds it; left out at the top), its ways (answer ids of a choice, then and otherwise of "
                        + "an if, the outcomes of a contributed node), the speaker of each line, the target of each "
                        + "jump, the payload type of a contributed node, and the names of the texts to write with "
                        + "document_texts_change. A held node belongs to a module that is turned off or cannot be "
                        + "read; nothing new may go in it. kinds lists the contributed nodes the modules that are "
                        + "turned on add, with the schema of their data. The version is what the tools that change a "
                        + "dialog ask for. The words come from document_texts_read; problems come from "
                        + "problems_read.")
                .intent(ToolIntent.READ)
                .documents(DialogApi.TYPE)
                .idempotent(true);
        module.tool(DialogAgents.NODES_ADD, new NodesAddTool())
                .title("Add nodes to a dialog")
                .description("Adds nodes and answers to one dialog, in order, as one change, at the version "
                        + "dialog_read gave. Kinds: line (speaker: a cast id), choice (answers: up to 8 ids), if, "
                        + "change, jump (target), call (scene: a scene id), end, contributed (fields.payload of a "
                        + "kind dialog_read lists), answer (choice: its choice). in names the place (a choice and "
                        + "answer, an if and then or otherwise, a contributed node and one of its ways; left out, the "
                        + "top); after or first the spot. Each new part gets its own id; an id you give names it only "
                        + "within the call. fields: a JSON object of name, note and what the kind takes (line: "
                        + "expression, voice; if: when; change: effects; answer: when, once, effects). Refused, "
                        + "writing nothing: a name already used as an id, a missing or held place, over 7 levels, "
                        + "2000 nodes or 8 answers, a speaker outside the cast, another field. The answer gives the "
                        + "new ids and text slots. Kept as a suggestion, a call cannot build on an earlier one: build "
                        + "a part in one call.")
                .intent(ToolIntent.CHANGE)
                .documents(DialogApi.TYPE);
        module.tool(DialogAgents.NODES_MOVE, new NodesMoveTool())
                .title("Move nodes of a dialog")
                .description("Moves nodes, each with everything inside it, and answers within their choice, in order, "
                        + "as one change. Give the version dialog_read returned: if the dialog has changed since, "
                        + "nothing is written. A node goes to a place with in (a choice and an answer id, or a "
                        + "condition and then or otherwise; left out, the top), at the end of that place, behind the "
                        + "node named by after, or first. An answer (give its choice) goes behind after, first, or "
                        + "to the end. Refused, and nothing is written: a node into itself or what it holds, a place "
                        + "that is not there, or deeper than 7 levels with what it holds. A move changes no words.")
                .intent(ToolIntent.CHANGE)
                .documents(DialogApi.TYPE);
        module.tool(DialogAgents.NODES_REMOVE, new NodesRemoveTool())
                .title("Remove nodes from a dialog")
                .description("Removes nodes and answers, in order, as one change. Give the version dialog_read "
                        + "returned: if the dialog has changed since, nothing is written. A node goes with "
                        + "everything inside it; with keepInner true, what it holds takes its place instead. An "
                        + "answer (give its choice) goes with the nodes inside it. A removal that would leave a jump "
                        + "leading nowhere is refused: remove the jump too, or move it first. The words of what is "
                        + "removed are set aside, not deleted: an undo brings the nodes back with their words.")
                .intent(ToolIntent.DELETE)
                .documents(DialogApi.TYPE);
    }
}
