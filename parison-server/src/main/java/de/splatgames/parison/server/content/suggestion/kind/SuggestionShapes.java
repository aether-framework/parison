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

package de.splatgames.parison.server.content.suggestion.kind;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the shape of a suggestion before it is stored, writes its target in one canonical form, and decides how a new
 * suggestion of a connection meets that connection's open one on the same target.
 *
 * <p>The shapes are those of the package comment of {@code content.suggestion.service}. A draft that does not fit is
 * refused as a whole: nothing of a suggestion is guessed. The canonical target names its fields in a fixed order, so
 * two targets of one place are equal as JSON.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SuggestionShapes {

    /**
     * The most cells one chunk suggestion names: every cell of the chunk.
     */
    public static final int MAX_CELLS = GridChunk.CELLS;

    /**
     * The longest reason, in characters.
     */
    public static final int MAX_REASON = 500;

    /**
     * The longest name of an object a suggestion keeps for the people who review it, in characters.
     */
    public static final int MAX_OBJECT_NAME = 255;

    /**
     * The largest cell value, as an unsigned 32-bit number.
     */
    private static final long MAX_VALUE = 0xFFFF_FFFFL;

    /**
     * The object operations a suggestion may carry.
     */
    private static final Set<String> OBJECT_KINDS = Set.of("objects.create", "objects.update", "objects.move",
            "objects.delete");

    /**
     * The document actions a suggestion may carry.
     */
    private static final Set<String> DOCUMENT_ACTIONS = Set.of("create", "delete", "rename", "move");

    /**
     * Builds JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Not instantiable.
     */
    private SuggestionShapes() {
    }

    /**
     * Checks a draft and returns it in canonical form: the target with its fields in a fixed order, a base of "no
     * value" as {@code null}, a removal as {@link MissingNode}, the reason on one line and at most {@value #MAX_REASON}
     * characters.
     *
     * @param draft the draft
     * @return the canonical draft
     * @throws IllegalArgumentException if the draft does not have the shape of its kind; the message names the problem
     * @throws NullPointerException     if {@code draft} is {@code null}
     */
    @NotNull
    public static SuggestionDraft canonical(@NotNull final SuggestionDraft draft) {
        Objects.requireNonNull(draft, "draft");
        final String reason = reason(draft.reason());
        return switch (draft.kind()) {
            case PATH -> path(draft, reason);
            case OBJECT -> object(draft, reason);
            case CELLS -> cells(draft, reason);
            case DOCUMENT -> document(draft, reason);
        };
    }

    /**
     * Tells how a new suggestion meets an open one of the same connection, document and kind.
     *
     * @param open  the open suggestion
     * @param draft the new suggestion, canonical
     * @return what to do with the open one and what to store
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Meeting meet(@NotNull final Suggestion open, @NotNull final SuggestionDraft draft) {
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(draft, "draft");
        if (open.kind() != draft.kind() || !Objects.equals(open.documentId(), draft.documentId())) {
            return Meeting.APART;
        }
        return switch (draft.kind()) {
            // One value has one open suggestion; the newer one, with the module that proposed it, replaces it.
            case PATH -> open.target().path("path").equals(draft.target().path("path")) ? Meeting.replace(draft)
                    : Meeting.APART;
            case CELLS -> open.target().equals(draft.target()) ? Meeting.replace(mergeCells(open, draft))
                    : Meeting.APART;
            case OBJECT -> sameObject(open.target(), draft.target()) ? meetObject(open, draft) : Meeting.APART;
            case DOCUMENT -> meetDocument(open, draft);
        };
    }

    /**
     * Returns the action of an object suggestion's operation, such as {@code update}.
     *
     * @param proposed the proposal, {@code {"kind", "data"}}
     * @return the action
     */
    @NotNull
    public static String objectAction(@NotNull final JsonNode proposed) {
        return proposed.path("kind").asString().substring("objects.".length());
    }

    /**
     * Returns the cells of a chunk suggestion as triples.
     *
     * @param cells the flat array {@code [x, y, value, ...]}
     * @return the triples, {@code x}, {@code y} and the value as an unsigned number
     */
    @NotNull
    public static long[][] triples(@NotNull final JsonNode cells) {
        final long[][] triples = new long[cells.size() / 3][];
        for (int index = 0; index + 2 < cells.size(); index += 3) {
            triples[index / 3] = new long[]{cells.get(index).asLong(), cells.get(index + 1).asLong(),
                    cells.get(index + 2).asLong()};
        }
        return triples;
    }

    /**
     * Checks a value suggestion.
     *
     * @param draft  the draft
     * @param reason the canonical reason
     * @return the canonical draft
     */
    @NotNull
    private static SuggestionDraft path(@NotNull final SuggestionDraft draft, @Nullable final String reason) {
        final JsonNode text = draft.target().get("path");
        if (text == null || !text.isString()) {
            throw new IllegalArgumentException("A value suggestion names its path as a text in \"path\"");
        }
        final DocumentPath path = DocumentPath.parse(text.stringValue());
        if (path.segments().isEmpty()) {
            throw new IllegalArgumentException("A value suggestion names a value below the document's root");
        }
        final JsonNode base = absentAsNull(draft.base());
        final JsonNode proposed = draft.proposed();
        if (base == null && proposed.isMissingNode()) {
            throw new IllegalArgumentException("A value suggestion either reads a value or proposes one");
        }
        final ObjectNode target = NODES.objectNode().put("path", path.toString());
        // The module whose action proposed the value: the guard judges the accepted change as that module's.
        module(draft.target(), target);
        return new SuggestionDraft(draft.projectId(), draft.documentId(), SuggestionKind.PATH, target, copy(base),
                proposed.deepCopy(), reason);
    }

    /**
     * Checks an object suggestion.
     *
     * @param draft  the draft
     * @param reason the canonical reason
     * @return the canonical draft
     */
    @NotNull
    private static SuggestionDraft object(@NotNull final SuggestionDraft draft, @Nullable final String reason) {
        final String part = text(draft.target(), "part", "An object suggestion");
        final String layer = text(draft.target(), "layer", "An object suggestion");
        final String id = text(draft.target(), "id", "An object suggestion");
        final String kind = draft.proposed().path("kind").asString("");
        if (!OBJECT_KINDS.contains(kind)) {
            throw new IllegalArgumentException("An object suggestion proposes one of " + OBJECT_KINDS + ", not \""
                    + kind + "\"");
        }
        final JsonNode given = draft.proposed().get("data");
        if (!(given instanceof final ObjectNode data)) {
            throw new IllegalArgumentException("An object suggestion carries the operation's payload in \"data\"");
        }
        final ObjectNode payload = data.deepCopy();
        for (final Map.Entry<String, String> named : Map.of("part", part, "layer", layer, "id", id).entrySet()) {
            final JsonNode value = payload.get(named.getKey());
            if (value != null && !(value.isString() && value.stringValue().equals(named.getValue()))) {
                throw new IllegalArgumentException("The payload of an object suggestion names another "
                        + named.getKey() + " than its target");
            }
            payload.put(named.getKey(), named.getValue());
        }
        if (kind.equals("objects.update") && !(payload.get("changes") instanceof ObjectNode)) {
            throw new IllegalArgumentException("A change of an object carries its changes in \"changes\"");
        }
        if (kind.equals("objects.move") && !(payload.path("x").isNumber() && payload.path("y").isNumber())) {
            throw new IllegalArgumentException("A move of an object carries the numbers \"x\" and \"y\"");
        }
        final boolean create = kind.equals("objects.create");
        final JsonNode base = absentAsNull(draft.base());
        if (create) {
            if (base != null && !base.isNull()) {
                throw new IllegalArgumentException("A proposed object has no base");
            }
            if (!(payload.get("object") instanceof ObjectNode)) {
                throw new IllegalArgumentException("A proposed object carries the object in \"object\"");
            }
            payload.remove("base");
        } else {
            if (!(base instanceof ObjectNode)) {
                throw new IllegalArgumentException("A suggestion that changes, moves or deletes an object names what "
                        + "the agent read of it as its base");
            }
            final String unread = unread(kind, payload, base);
            if (unread != null) {
                throw new IllegalArgumentException("A suggestion that changes or moves an object names in its base "
                        + "what the agent read of every field it changes; it does not name \"" + unread + "\"");
            }
            payload.set("base", base.deepCopy());
        }
        final ObjectNode target = NODES.objectNode().put("part", part).put("layer", layer).put("id", id);
        final JsonNode name = draft.target().get("name");
        if (name != null && name.isString() && !name.stringValue().isBlank()) {
            final String line = name.stringValue().strip().replaceAll("\\s+", " ");
            target.put("name", line.length() <= MAX_OBJECT_NAME ? line : line.substring(0, MAX_OBJECT_NAME - 1)
                    + "…");
        }
        final ObjectNode proposed = NODES.objectNode().put("kind", kind);
        proposed.set("data", payload);
        return new SuggestionDraft(draft.projectId(), draft.documentId(), SuggestionKind.OBJECT, target,
                create ? null : base.deepCopy(), proposed, reason);
    }

    /**
     * Checks a chunk suggestion.
     *
     * @param draft  the draft
     * @param reason the canonical reason
     * @return the canonical draft
     */
    @NotNull
    private static SuggestionDraft cells(@NotNull final SuggestionDraft draft, @Nullable final String reason) {
        final String part = text(draft.target(), "part", "A tile suggestion");
        final String layer = text(draft.target(), "layer", "A tile suggestion");
        final JsonNode x = draft.target().get("x");
        final JsonNode y = draft.target().get("y");
        if (x == null || !x.isIntegralNumber() || !x.canConvertToInt() || y == null || !y.isIntegralNumber()
                || !y.canConvertToInt()) {
            throw new IllegalArgumentException("A tile suggestion names its chunk with whole numbers \"x\" and \"y\"");
        }
        final JsonNode base = draft.base();
        final JsonNode proposed = draft.proposed();
        if (base == null || !base.isArray() || !proposed.isArray() || base.size() != proposed.size()
                || base.isEmpty() || base.size() % 3 != 0) {
            throw new IllegalArgumentException("A tile suggestion has its cells as two flat arrays [x, y, value, ...] "
                    + "of one length, base and proposed");
        }
        if (base.size() / 3 > MAX_CELLS) {
            throw new IllegalArgumentException("A tile suggestion names at most " + MAX_CELLS + " cells");
        }
        final Set<Integer> seen = new java.util.HashSet<>();
        final ArrayNode before = NODES.arrayNode();
        final ArrayNode after = NODES.arrayNode();
        for (int index = 0; index < base.size(); index += 3) {
            final int cellX = coordinate(base.get(index));
            final int cellY = coordinate(base.get(index + 1));
            if (cellX != coordinate(proposed.get(index)) || cellY != coordinate(proposed.get(index + 1))) {
                throw new IllegalArgumentException("Base and proposed of a tile suggestion name the same cells in the "
                        + "same order");
            }
            if (!seen.add(cellY * GridChunk.SIZE + cellX)) {
                throw new IllegalArgumentException("A tile suggestion names the cell " + cellX + "," + cellY
                        + " twice");
            }
            before.add(cellX).add(cellY).add(value(base.get(index + 2)));
            after.add(cellX).add(cellY).add(value(proposed.get(index + 2)));
        }
        final ObjectNode target = NODES.objectNode().put("part", part).put("layer", layer).put("x", x.intValue())
                .put("y", y.intValue());
        return new SuggestionDraft(draft.projectId(), draft.documentId(), SuggestionKind.CELLS, target, before, after,
                reason);
    }

    /**
     * Checks a document suggestion.
     *
     * @param draft  the draft
     * @param reason the canonical reason
     * @return the canonical draft
     */
    @NotNull
    private static SuggestionDraft document(@NotNull final SuggestionDraft draft, @Nullable final String reason) {
        final String action = text(draft.target(), "action", "A document suggestion");
        if (!DOCUMENT_ACTIONS.contains(action)) {
            throw new IllegalArgumentException("A document suggestion is one of " + DOCUMENT_ACTIONS + ", not \""
                    + action + "\"");
        }
        final ObjectNode target = NODES.objectNode().put("action", action);
        final JsonNode given = draft.proposed();
        final ObjectNode proposed = NODES.objectNode();
        if (action.equals("create")) {
            if (draft.documentId() != null || absentAsNull(draft.base()) != null) {
                throw new IllegalArgumentException("A proposed document has no document and no base yet");
            }
            final String type = text(given, "type", "A proposed document");
            final int colon = type.indexOf(':');
            if (colon <= 0 || colon == type.length() - 1) {
                throw new IllegalArgumentException("A proposed document names its type as <module>:<type>, not \""
                        + type + "\"");
            }
            proposed.put("type", type);
            proposed.put("folder", folder(given));
            proposed.put("name", text(given, "name", "A proposed document"));
            final JsonNode content = given.get("content");
            if (content == null || content.isMissingNode() || content.isNull()) {
                throw new IllegalArgumentException("A proposed document carries its content");
            }
            proposed.set("content", content.deepCopy());
            // The module whose action proposed the document: the guard judges the creation as that module's.
            module(draft.target(), target);
            final JsonNode chosen = given.get("id");
            if (chosen != null && !chosen.isNull()) {
                // The id the module chose; the accepted document gets it, so the module's references to it hold.
                proposed.put("id", chosenId(chosen).toString());
            }
            return new SuggestionDraft(draft.projectId(), null, SuggestionKind.DOCUMENT, target, null, proposed,
                    reason);
        }
        if (draft.documentId() == null) {
            throw new IllegalArgumentException("A suggestion to " + action + " a document names the document");
        }
        final JsonNode version = draft.base() == null ? null : draft.base().get("version");
        if (version == null || !version.isIntegralNumber() || version.longValue() < 0) {
            throw new IllegalArgumentException("A suggestion to " + action + " a document names the version the "
                    + "agent read as its base");
        }
        switch (action) {
            case "rename" -> proposed.put("name", text(given, "name", "A renaming"));
            case "move" -> proposed.put("folder", folder(given));
            default -> {
                // A deletion proposes nothing beyond itself.
            }
        }
        return new SuggestionDraft(draft.projectId(), draft.documentId(), SuggestionKind.DOCUMENT, target,
                NODES.objectNode().put("version", version.longValue()), proposed, reason);
    }

    /**
     * Merges a chunk suggestion into the open one of the same chunk: the cells of both, the new one's where both name
     * a cell.
     *
     * @param open  the open suggestion
     * @param draft the new one
     * @return the merged draft
     */
    @NotNull
    private static SuggestionDraft mergeCells(@NotNull final Suggestion open, @NotNull final SuggestionDraft draft) {
        final Map<Integer, long[]> before = new LinkedHashMap<>();
        final Map<Integer, long[]> after = new LinkedHashMap<>();
        final long[][] oldBase = triples(Objects.requireNonNull(open.base(), "base"));
        final long[][] oldProposed = triples(open.proposed());
        for (int index = 0; index < oldBase.length; index++) {
            final int key = (int) (oldBase[index][1] * GridChunk.SIZE + oldBase[index][0]);
            before.put(key, oldBase[index]);
            after.put(key, oldProposed[index]);
        }
        final long[][] newBase = triples(Objects.requireNonNull(draft.base(), "base"));
        final long[][] newProposed = triples(draft.proposed());
        for (int index = 0; index < newBase.length; index++) {
            final int key = (int) (newBase[index][1] * GridChunk.SIZE + newBase[index][0]);
            before.remove(key);
            after.remove(key);
            before.put(key, newBase[index]);
            after.put(key, newProposed[index]);
        }
        final ArrayNode base = NODES.arrayNode();
        final ArrayNode proposed = NODES.arrayNode();
        before.values().forEach(cell -> base.add(cell[0]).add(cell[1]).add(cell[2]));
        after.values().forEach(cell -> proposed.add(cell[0]).add(cell[1]).add(cell[2]));
        return new SuggestionDraft(draft.projectId(), draft.documentId(), SuggestionKind.CELLS, draft.target(), base,
                proposed, draft.reason() != null ? draft.reason() : open.reason());
    }

    /**
     * Finds a field an object change or move writes that its base does not name, so the base cannot tell whether
     * someone changed that field since the agent read it.
     *
     * @param kind    the operation
     * @param payload the operation's payload
     * @param base    what the agent read of the object
     * @return the first field the base leaves out, or {@code null} if it names every one, or for another operation
     */
    @Nullable
    public static String unread(@NotNull final String kind, @NotNull final JsonNode payload,
                                @NotNull final JsonNode base) {
        final List<String> written = new ArrayList<>();
        if (kind.equals("objects.update")) {
            written.addAll(payload.path("changes").propertyNames());
        } else if (kind.equals("objects.move")) {
            written.add("x");
            written.add("y");
        }
        for (final String field : written) {
            if (!base.has(field)) {
                return field;
            }
        }
        return null;
    }

    /**
     * Decides how a new object suggestion meets the open one on the same object: a change or move of an object the
     * agent proposed folds into the proposal, a deletion of it withdraws the proposal, two changes join, and anything
     * else replaces the open one.
     *
     * @param open  the open suggestion
     * @param draft the new one
     * @return the meeting
     */
    @NotNull
    private static Meeting meetObject(@NotNull final Suggestion open, @NotNull final SuggestionDraft draft) {
        final String was = objectAction(open.proposed());
        final String now = objectAction(draft.proposed());
        final JsonNode data = draft.proposed().get("data");
        if (was.equals("create")) {
            final ObjectNode object = ((ObjectNode) open.proposed().get("data").get("object")).deepCopy();
            switch (now) {
                case "delete" -> {
                    return Meeting.WITHDRAW;
                }
                case "update" -> data.path("changes").properties().forEach(change -> {
                    if (change.getValue().isNull()) {
                        object.remove(change.getKey());
                    } else {
                        object.set(change.getKey(), change.getValue().deepCopy());
                    }
                });
                case "move" -> {
                    object.set("x", data.get("x").deepCopy());
                    object.set("y", data.get("y").deepCopy());
                }
                default -> {
                    return Meeting.replace(draft);
                }
            }
            final ObjectNode proposed = (ObjectNode) open.proposed().deepCopy();
            ((ObjectNode) proposed.get("data")).set("object", object);
            return Meeting.replace(new SuggestionDraft(draft.projectId(), draft.documentId(), SuggestionKind.OBJECT,
                    draft.target(), null, proposed, draft.reason() != null ? draft.reason() : open.reason()));
        }
        if (was.equals("update") && now.equals("update")) {
            final ObjectNode changes = open.proposed().get("data").path("changes") instanceof final ObjectNode old
                    ? old.deepCopy() : NODES.objectNode();
            final ObjectNode base = open.base() instanceof final ObjectNode old ? old.deepCopy() : NODES.objectNode();
            data.path("changes").properties().forEach(change -> changes.set(change.getKey(),
                    change.getValue().deepCopy()));
            Objects.requireNonNull(draft.base(), "base").properties().forEach(field -> base.set(field.getKey(),
                    field.getValue().deepCopy()));
            final ObjectNode proposed = (ObjectNode) draft.proposed().deepCopy();
            ((ObjectNode) proposed.get("data")).set("changes", changes);
            ((ObjectNode) proposed.get("data")).set("base", base.deepCopy());
            return Meeting.replace(new SuggestionDraft(draft.projectId(), draft.documentId(), SuggestionKind.OBJECT,
                    draft.target(), base, proposed, draft.reason() != null ? draft.reason() : open.reason()));
        }
        return Meeting.replace(draft);
    }

    /**
     * Decides how a new document suggestion meets an open one: the same action on the same document replaces it, as
     * does a creation of the same name in the same folder.
     *
     * @param open  the open suggestion
     * @param draft the new one
     * @return the meeting
     */
    @NotNull
    private static Meeting meetDocument(@NotNull final Suggestion open, @NotNull final SuggestionDraft draft) {
        if (!open.target().equals(draft.target())) {
            return Meeting.APART;
        }
        if (draft.documentId() != null) {
            return Meeting.replace(draft);
        }
        final boolean sameName = open.proposed().path("name").asString("").toLowerCase(Locale.ROOT)
                .equals(draft.proposed().path("name").asString("").toLowerCase(Locale.ROOT));
        final boolean sameFolder = open.proposed().path("folder").equals(draft.proposed().path("folder"));
        return sameName && sameFolder ? Meeting.replace(draft) : Meeting.APART;
    }

    /**
     * Tells whether two object targets name the same object: the same kind, layer and id, whatever name each carries
     * for the people who review it.
     *
     * @param one   a target
     * @param other another target
     * @return {@code true} for the same object
     */
    private static boolean sameObject(@NotNull final JsonNode one, @NotNull final JsonNode other) {
        return one.path("part").equals(other.path("part")) && one.path("layer").equals(other.path("layer"))
                && one.path("id").equals(other.path("id"));
    }

    /**
     * Reads a required text field.
     *
     * @param node  the object
     * @param field the field
     * @param what  the thing checked, for the message
     * @return the text, not blank
     */
    @NotNull
    private static String text(@NotNull final JsonNode node, @NotNull final String field, @NotNull final String what) {
        final JsonNode value = node.get(field);
        if (value == null || !value.isString() || value.stringValue().isBlank()) {
            throw new IllegalArgumentException(what + " names \"" + field + "\" as a text that is not blank");
        }
        return value.stringValue();
    }

    /**
     * Copies the module that proposed a suggestion, if the draft names one.
     *
     * @param given  the draft's target
     * @param target the canonical target
     * @throws IllegalArgumentException if {@code "module"} is not a module id
     */
    private static void module(@NotNull final JsonNode given, @NotNull final ObjectNode target) {
        final JsonNode module = given.get("module");
        if (module == null || module.isNull()) {
            return;
        }
        if (!module.isString() || !ModuleId.isValid(module.stringValue())) {
            throw new IllegalArgumentException("A suggestion names the module that proposed it as a module id in "
                    + "\"module\"");
        }
        target.put("module", module.stringValue());
    }

    /**
     * Reads the id a module chose for a proposed document.
     *
     * @param chosen the proposed {@code id}
     * @return the id
     * @throws IllegalArgumentException if it is not the text of a UUID
     */
    @NotNull
    private static UUID chosenId(@NotNull final JsonNode chosen) {
        if (!chosen.isString()) {
            throw new IllegalArgumentException("A proposed document names the id its module chose as a text in "
                    + "\"id\"");
        }
        try {
            return UUID.fromString(chosen.stringValue());
        } catch (final IllegalArgumentException notAnId) {
            throw new IllegalArgumentException("A proposed document names the id its module chose as a UUID, not \""
                    + chosen.stringValue() + "\"", notAnId);
        }
    }

    /**
     * Reads the folder of a proposed creation or move: an id, or {@code null} for the top of the project.
     *
     * @param proposed the proposal
     * @return the folder's id as text, or {@code null}
     */
    @Nullable
    private static String folder(@NotNull final JsonNode proposed) {
        final JsonNode folder = proposed.get("folder");
        if (folder == null || folder.isNull()) {
            return null;
        }
        if (!folder.isString()) {
            throw new IllegalArgumentException("A folder is named by its id, or null for the top of the project");
        }
        try {
            return UUID.fromString(folder.stringValue()).toString();
        } catch (final IllegalArgumentException invalid) {
            throw new IllegalArgumentException("\"" + folder.stringValue() + "\" is no folder id", invalid);
        }
    }

    /**
     * Reads a chunk-local coordinate.
     *
     * @param node the number
     * @return the coordinate, 0 to 31
     */
    private static int coordinate(@Nullable final JsonNode node) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToInt() || node.intValue() < 0
                || node.intValue() >= GridChunk.SIZE) {
            throw new IllegalArgumentException("The cells of a tile suggestion have coordinates inside their chunk, "
                    + "0 to " + (GridChunk.SIZE - 1));
        }
        return node.intValue();
    }

    /**
     * Reads a cell value.
     *
     * @param node the number
     * @return the value, an unsigned 32-bit number
     */
    private static long value(@Nullable final JsonNode node) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong() || node.longValue() < 0
                || node.longValue() > MAX_VALUE) {
            throw new IllegalArgumentException("A cell value is a whole number from 0 to " + MAX_VALUE);
        }
        return node.longValue();
    }

    /**
     * Turns "no value" into {@code null}.
     *
     * @param value a value, {@code null} or {@link MissingNode} for none
     * @return the value, or {@code null}
     */
    @Nullable
    private static JsonNode absentAsNull(@Nullable final JsonNode value) {
        return value == null || value.isMissingNode() ? null : value;
    }

    /**
     * Copies a value.
     *
     * @param value the value, or {@code null}
     * @return the copy, or {@code null}
     */
    @Nullable
    private static JsonNode copy(@Nullable final JsonNode value) {
        return value == null ? null : value.deepCopy();
    }

    /**
     * Puts a reason on one line and cuts it to {@value #MAX_REASON} characters.
     *
     * @param reason the reason, or {@code null}
     * @return the reason, or {@code null} when it is blank
     */
    @Nullable
    private static String reason(@Nullable final String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        final String line = reason.strip().replaceAll("\\s+", " ");
        return line.length() <= MAX_REASON ? line : line.substring(0, MAX_REASON - 1) + "…";
    }

    /**
     * How a new suggestion meets an open one of the same connection.
     *
     * @param kind   what happens
     * @param stored what to store instead of the new suggestion, or {@code null} unless {@link Kind#REPLACE}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Meeting(@NotNull Kind kind, @Nullable SuggestionDraft stored) {

        /**
         * They are about different things; both stay.
         */
        public static final Meeting APART = new Meeting(Kind.APART, null);

        /**
         * The new suggestion takes the open one back, and neither is stored.
         */
        public static final Meeting WITHDRAW = new Meeting(Kind.WITHDRAW, null);

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code kind} is {@code null}
         * @throws IllegalArgumentException if a replacement names nothing to store, or another meeting does
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Meeting {
            Objects.requireNonNull(kind, "kind");
            if ((kind == Kind.REPLACE) != (stored != null)) {
                throw new IllegalArgumentException("Only a replacement stores a suggestion");
            }
        }

        /**
         * Creates a replacement.
         *
         * @param stored what replaces the open suggestion
         * @return the meeting
         */
        @NotNull
        public static Meeting replace(@NotNull final SuggestionDraft stored) {
            return new Meeting(Kind.REPLACE, stored);
        }

        /**
         * What happens when a new suggestion meets an open one.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public enum Kind {

            /**
             * Both stay.
             */
            APART,

            /**
             * The open one goes and {@link Meeting#stored()} takes its place.
             */
            REPLACE,

            /**
             * The open one goes and nothing is stored.
             */
            WITHDRAW
        }
    }

    /**
     * Lists the cells of a chunk suggestion as grid coordinates.
     *
     * @param suggestion the chunk suggestion
     * @return {@code [x, y]} per cell, in the grid's coordinates
     */
    @NotNull
    public static List<int[]> gridCells(@NotNull final Suggestion suggestion) {
        final int chunkX = suggestion.target().path("x").asInt();
        final int chunkY = suggestion.target().path("y").asInt();
        final long[][] cells = triples(suggestion.proposed());
        final List<int[]> grid = new java.util.ArrayList<>(cells.length);
        for (final long[] cell : cells) {
            grid.add(new int[]{chunkX * GridChunk.SIZE + (int) cell[0], chunkY * GridChunk.SIZE + (int) cell[1]});
        }
        return grid;
    }
}
