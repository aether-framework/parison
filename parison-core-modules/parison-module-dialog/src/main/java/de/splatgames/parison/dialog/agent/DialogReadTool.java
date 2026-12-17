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

import de.splatgames.parison.dialog.agent.DialogAgents.At;
import de.splatgames.parison.dialog.agent.DialogAgents.Member;
import de.splatgames.parison.dialog.agent.DialogAgents.OpenedDialog;
import de.splatgames.parison.dialog.agent.DialogAgents.ReadDialog;
import de.splatgames.parison.dialog.agent.DialogAgents.Shown;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Reads a dialog as the node tools address it: every node with its id, kind and place, the ways each node holds
 * nodes in, who takes part, the names of the texts, the kinds other modules add, and the version to give back to a
 * tool that changes it.
 *
 * <p>A node of another module shows its payload type, its outcomes and its texts as the module reads them; one no
 * switched-on module can read is held, as the browser's editor holds it, and nothing new may go in it.
 *
 * <p>The words themselves come from {@code document_texts_read}; whether the dialog is sound comes from
 * {@code problems_read}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DialogReadTool implements ToolProvider<ReadDialog, OpenedDialog> {

    /**
     * Makes the tool.
     */
    DialogReadTool() {
        // Nothing to set up.
    }

    /**
     * Reads the dialog and returns its cast, its nodes with their places and text slots, and its version.
     *
     * @param call the call
     * @return the dialog as the tools address it
     * @throws ToolFailure if there is no dialog with the id the caller may see
     */
    @NotNull
    @Override
    public ToolResult<OpenedDialog> call(@NotNull final ToolCall<ReadDialog> call) throws ToolFailure {
        final String id = call.input().dialog();
        final DocumentRef ref;
        try {
            ref = DocumentRef.of(id);
        } catch (final IllegalArgumentException invalid) {
            throw new ToolFailure(id + " is no document id; list the dialogs with documents_read");
        }
        final ProjectDocument<Dialog> document = call.find(DialogApi.TYPE, ref)
                .orElseThrow(() -> new ToolFailure("There is no dialog " + id + " you may see; list them with "
                        + "documents_read"));
        final DialogDocument dialog = DialogDocuments.of(document.content());
        final List<Member> cast = new ArrayList<>();
        dialog.cast().forEach(member -> cast.add(new Member(member.id(), member.isPlayer())));
        dialog.unread().forEach(member -> cast.add(new Member(member.id(), false)));
        final JsonNode stored = DialogChange.encode(dialog).path("nodes");
        final KnownNodes kinds = DialogChange.kindsOf(call);
        final List<Shown> nodes = new ArrayList<>();
        for (int index = 0; index < dialog.nodes().size(); index++) {
            nodes.add(shown(dialog.nodes().get(index), stored.path(index), kinds));
        }
        final List<String> offered = new ArrayList<>();
        kinds.all().forEach(kind -> offered.add(kind.describe().toString()));
        return ToolResult.of(new OpenedDialog(id, document.name(), dialog.key(), DialogChange.versionOf(dialog),
                List.copyOf(cast), List.copyOf(nodes), List.copyOf(offered)));
    }

    /**
     * Shows one node.
     *
     * @param node  the node as it was read
     * @param json  the node as it is stored
     * @param kinds the kinds of nodes the switched-on modules add
     * @return the node as an agent reads it
     */
    @NotNull
    private static Shown shown(@NotNull final DialogNode node, @NotNull final JsonNode json,
                               @NotNull final KnownNodes kinds) {
        final boolean unknown = node.body() instanceof NodeBody.Unknown;
        final String kind = unknown ? "unknown" : json.path("kind").stringValue("unknown");
        final Optional<At> in = node.in().map(within -> new At(within.node(), within.outcome()));
        final List<String> answers = new ArrayList<>();
        final List<String> slots = new ArrayList<>();
        Optional<String> speaker = Optional.empty();
        Optional<String> target = Optional.empty();
        switch (node.body()) {
            case NodeBody.Said said -> {
                speaker = Optional.ofNullable(json.path("line").path("speaker").stringValue(null));
                slots.add(TextNames.ofLine(node.id()));
            }
            case NodeBody.Asked asked -> {
                for (final JsonNode answer : Places.answersOf(json)) {
                    final String each = Places.id(answer);
                    answers.add(each);
                    slots.add(TextNames.ofAnswer(node.id(), each));
                }
            }
            case NodeBody.Jump jump -> target = Optional.of(jump.target());
            case NodeBody.Added added -> kinds.read(added.payload()).ifPresent(meaning -> meaning.texts()
                    .forEach(slot -> slots.add(TextNames.ofAdded(node.id(), slot.name()))));
            default -> {
                // The other kinds hold no texts the tools address.
            }
        }
        final Optional<List<String>> ways = Places.openWaysOf(json, kinds);
        final Optional<String> payload = node.body() instanceof NodeBody.Added(final var added)
                ? Optional.of(added.type().id()) : Optional.empty();
        return new Shown(node.id(), kind, in, node.name(), speaker, target, List.copyOf(answers), payload,
                ways.orElse(List.of()), ways.isEmpty(), List.copyOf(slots));
    }
}
