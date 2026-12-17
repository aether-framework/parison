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

import de.splatgames.parison.dialog.agent.DialogAgents.Added;
import de.splatgames.parison.dialog.agent.DialogAgents.ChangedDialog;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The frame of every tool that changes a dialog: it finds the dialog the agent may change, refuses a version that is
 * no longer current, lets the tool change the nodes, checks that the dialog can still be read and that no jump was
 * left leading nowhere, and writes the nodes as one edit, so the change is stored whole or not at all.
 *
 * <p>The first node a dialog gets also gives it its export key from its name, as the browser's editor does, so the
 * names of its texts never change when the dialog is renamed later.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DialogChange {

    /**
     * The place of the nodes in a stored dialog.
     */
    @NotNull
    private static final DocumentPath NODES = DocumentPath.ROOT.property("nodes");

    /**
     * The place of the export key in a stored dialog.
     */
    @NotNull
    private static final DocumentPath KEY = DocumentPath.ROOT.property("key");

    /**
     * The longest export key the editor makes from a name.
     */
    private static final int MOST_KEY = 60;

    /**
     * Not instantiable.
     */
    private DialogChange() {
    }

    /**
     * Applies a change to one dialog and answers with its new version.
     *
     * @param call    the tool call
     * @param dialog  the id of the dialog
     * @param version the version the agent read
     * @param change  what to do with the nodes
     * @param <I>     the input of the tool
     * @return the result, with the edit unless nothing changed
     * @throws ToolFailure if the dialog is not there, its version is stale, the change is refused, or the dialog
     *                     would no longer read
     */
    @NotNull
    static <I extends Record> ToolResult<ChangedDialog> apply(@NotNull final ToolCall<I> call,
                                                              @NotNull final String dialog,
                                                              @NotNull final String version,
                                                              @NotNull final Change change) throws ToolFailure {
        final DocumentRef ref = ref(dialog);
        final ProjectDocument<Dialog> document = call.find(DialogApi.TYPE, ref)
                .orElseThrow(() -> new ToolFailure("Nothing was written: there is no dialog " + dialog
                        + " you may change; list them with documents_read"));
        final DialogDocument before = DialogDocuments.of(document.content());
        final String now = versionOf(before);
        if (!now.equals(version)) {
            throw new ToolFailure("Nothing was written: the dialog changed since you read it (you hold version "
                    + version + ", it is version " + now + "). Read it again with dialog__dialog_read and repeat the "
                    + "change.");
        }
        final ObjectNode stored = encode(before);
        final List<ObjectNode> nodes = new ArrayList<>();
        stored.path("nodes").forEach(node -> nodes.add((ObjectNode) node));
        final Work work = new Work(before, nodes, kindsOf(call));
        change.apply(work);
        final ArrayNode beforeNodes = (ArrayNode) stored.get("nodes");
        final ArrayNode afterNodes = JsonNodeFactory.instance.arrayNode();
        work.nodes.forEach(afterNodes::add);
        final String key = before.key().isBlank() && before.nodes().isEmpty() && !work.nodes.isEmpty()
                ? keyOf(document.name()) : before.key();
        final ObjectNode written = stored.deepCopy();
        written.set("nodes", afterNodes);
        written.put("key", key);
        final DialogDocument after = decode(written);
        refuseUnreadable(work);
        refuseLostJumps(before, work);
        final List<String> removed = removed(before, after);
        if (beforeNodes.equals(afterNodes)) {
            return ToolResult.of(new ChangedDialog(now, before.nodes().size(), List.copyOf(work.added), removed));
        }
        call.edits().set(ref, NODES, beforeNodes, afterNodes);
        if (!key.equals(before.key())) {
            call.edits().set(ref, KEY, JsonNodeFactory.instance.stringNode(before.key()),
                    JsonNodeFactory.instance.stringNode(key));
        }
        return ToolResult.of(new ChangedDialog(versionOf(after), after.nodes().size(), List.copyOf(work.added),
                removed), call.edits());
    }

    /**
     * Returns the kinds of nodes the switched-on modules add, as the browser's editor knows them.
     *
     * @param call the tool call
     * @return the kinds; none if the project offers no list of them, so every other module's node is held
     */
    @NotNull
    static KnownNodes kindsOf(@NotNull final ToolCall<?> call) {
        return KnownNodes.of(call.services().find(DialogApi.KINDS).orElse(List::of));
    }

    /**
     * Refuses a call with more parts than one call may carry.
     *
     * @param parts how many parts the call carries
     * @throws ToolFailure if there are more than {@link DialogAgents#MOST_PARTS}
     */
    static void bounded(final int parts) throws ToolFailure {
        if (parts > DialogAgents.MOST_PARTS) {
            throw new ToolFailure("Nothing was written: one call carries at most " + DialogAgents.MOST_PARTS
                    + " parts; split the change");
        }
    }

    /**
     * Returns the version of a dialog.
     *
     * @param dialog the dialog
     * @return sixteen hexadecimal characters; the same dialog always has the same
     */
    @NotNull
    static String versionOf(@NotNull final DialogDocument dialog) {
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(encode(dialog).toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (final NoSuchAlgorithmException missing) {
            throw new IllegalStateException("Every Java platform has SHA-256", missing);
        }
    }

    /**
     * Returns a dialog as it is stored.
     *
     * @param dialog the dialog
     * @return its JSON
     */
    @NotNull
    static ObjectNode encode(@NotNull final DialogDocument dialog) {
        return (ObjectNode) DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, dialog).result()
                .orElseThrow(() -> new IllegalStateException("A dialog that was read can be written again"));
    }

    /**
     * Makes the export key of a dialog from its name, as the browser's editor does.
     *
     * @param name the name
     * @return the key; empty when the name has no letter or digit
     */
    @NotNull
    static String keyOf(@NotNull final String name) {
        final String key = name.toLowerCase(Locale.ENGLISH).replaceAll("[^\\p{L}\\p{N}]+", "_")
                .replaceAll("^_|_$", "");
        return key.length() > MOST_KEY ? key.substring(0, MOST_KEY) : key;
    }

    /**
     * Reads a document id the agent gave.
     *
     * @param dialog the id
     * @return the reference
     * @throws ToolFailure if it is no document id
     */
    @NotNull
    private static DocumentRef ref(@NotNull final String dialog) throws ToolFailure {
        try {
            return DocumentRef.of(dialog);
        } catch (final IllegalArgumentException invalid) {
            throw new ToolFailure("Nothing was written: " + dialog + " is no document id; list the dialogs with "
                    + "documents_read");
        }
    }

    /**
     * Reads a changed dialog back.
     *
     * @param json the JSON
     * @return the dialog
     * @throws ToolFailure if it does not read
     */
    @NotNull
    private static DialogDocument decode(@NotNull final JsonNode json) throws ToolFailure {
        final var result = DialogDocument.CODEC.parse(JsonNodeOps.INSTANCE, json);
        if (result.result().isEmpty()) {
            throw new ToolFailure("Nothing was written: the dialog would not read: "
                    + result.error().map(Object::toString).orElse("unknown reason"));
        }
        return result.result().get();
    }

    /**
     * Refuses a node the change added or gave an answer that the dialog could only keep as unreadable.
     *
     * @param work the change
     * @throws ToolFailure if one does not read
     */
    private static void refuseUnreadable(@NotNull final Work work) throws ToolFailure {
        for (final String id : work.checked) {
            final ObjectNode node = Places.nodeOf(work.nodes, id);
            if (node == null) {
                continue;
            }
            try {
                DialogDocuments.readBody(node);
            } catch (final IllegalArgumentException malformed) {
                throw new ToolFailure("Nothing was written: the node " + id + " cannot be read: "
                        + malformed.getMessage());
            }
        }
    }

    /**
     * Refuses a change that leaves a jump leading nowhere: one it added, or one whose node it removed.
     *
     * @param before the dialog before
     * @param work   the change
     * @throws ToolFailure if a jump would lead nowhere
     */
    private static void refuseLostJumps(@NotNull final DialogDocument before, @NotNull final Work work)
            throws ToolFailure {
        final Set<String> was = new HashSet<>();
        before.nodes().forEach(node -> was.add(node.id()));
        final Set<String> is = new HashSet<>();
        work.nodes.forEach(node -> is.add(Places.id(node)));
        for (final ObjectNode node : work.nodes) {
            if (!"jump".equals(node.path("kind").stringValue(null))) {
                continue;
            }
            final String target = node.path("target").stringValue("");
            if (is.contains(target)) {
                continue;
            }
            if (!was.contains(Places.id(node))) {
                throw new ToolFailure("Nothing was written: the jump " + Places.id(node) + " leads to " + target
                        + ", which is no node of the dialog");
            }
            if (was.contains(target)) {
                throw new ToolFailure("Nothing was written: the jump " + Places.id(node) + " leads to " + target
                        + ", which this change removes. Remove the jump too, or move it elsewhere first");
            }
        }
    }

    /**
     * Returns the nodes a change removed.
     *
     * @param before the dialog before
     * @param after  the dialog after
     * @return their ids, in the order they stood
     */
    @NotNull
    private static List<String> removed(@NotNull final DialogDocument before, @NotNull final DialogDocument after) {
        final Set<String> left = new HashSet<>();
        after.nodes().forEach(node -> left.add(node.id()));
        return before.nodes().stream().map(node -> node.id()).filter(id -> !left.contains(id)).toList();
    }

    /**
     * A change in progress: the nodes as they are now and what the tool tells the agent afterwards.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Work {

        /**
         * The dialog as it was read.
         */
        @NotNull
        final DialogDocument dialog;

        /**
         * The nodes as they are now; each step of the change replaces the list.
         */
        @NotNull
        List<ObjectNode> nodes;

        /**
         * The kinds of nodes the switched-on modules add.
         */
        @NotNull
        final KnownNodes kinds;

        /**
         * What the change added, in order.
         */
        @NotNull
        final List<Added> added = new ArrayList<>();

        /**
         * The ids of the nodes whose fields the change wrote and that must read.
         */
        @NotNull
        final Set<String> checked = new LinkedHashSet<>();

        /**
         * Starts a change.
         *
         * @param dialog the dialog as it was read
         * @param nodes  its nodes as they are stored
         * @param kinds  the kinds of nodes the switched-on modules add
         */
        Work(@NotNull final DialogDocument dialog, @NotNull final List<ObjectNode> nodes,
             @NotNull final KnownNodes kinds) {
            this.dialog = Objects.requireNonNull(dialog, "dialog");
            this.nodes = List.copyOf(nodes);
            this.kinds = Objects.requireNonNull(kinds, "kinds");
        }
    }

    /**
     * What a tool does with the nodes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Change {

        /**
         * Changes the nodes.
         *
         * @param work the change in progress
         * @throws ToolFailure if the change is refused; nothing is written then
         */
        void apply(@NotNull final Work work) throws ToolFailure;
    }
}
