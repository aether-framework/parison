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

package de.splatgames.parison.module.api.tool.internal;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.Stamped;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.grid.GridEdit;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The {@link EditApplier} of Parison: applies a call's edits to documents' JSON exactly as the host stores them.
 *
 * <h2>Path edits</h2>
 * A {@link Edit.PathEdit} walks its {@link DocumentPath} from the root of a document stored whole, or from the
 * {@code {"head": ..., "parts": ...}} form of one stored in parts, where it may change the head but never a part
 * (objects and cells have their own edits). Every segment but the last must lead to a value that exists: a property
 * segment to a property of an object, an element segment to the element with that {@code id} of an array whose
 * elements are all objects with unique string ids. The last segment names the place that is set or removed. A new
 * element is appended to its array and must be an object whose {@code id} is the segment's id, so the array keeps its
 * ids unique; the {@code id} of an element is its identity and is never set or removed on its own. A JSON
 * {@code null} is a value like any other; only an absent value is "nothing".
 *
 * <h2>Object edits</h2>
 * An {@link Edit.ObjectEdit} finds the object by its id among the buckets of its kind and layer, checks the base as
 * the live object operation does (each property of an update's or move's base must still hold either its base or its
 * new value; a deletion's base must equal the whole object; absent and {@code null} properties count as the same),
 * stamps a created object with the kind's stamp, files the object into the bucket of its anchor, and asks the kind's
 * rule. A bucket left empty is removed.
 *
 * <h2>Cell edits</h2>
 * A {@link Edit.CellEdit} asks the grid's rule about its one cell first, as the live grid operation asks before it
 * writes, and then paints the cell whatever it holds. A chunk whose cells all become zero is removed.
 *
 * <h2>Document edits</h2>
 * A creation adds the document under the reference the {@link Context} gives it; a deletion removes the document; a
 * renaming or a move needs the document to exist and leaves its content as it is. Versions, names and folders are the
 * host's to check, since a document's JSON holds none of them.
 *
 * <p>The checks a host makes beyond the JSON, such as permissions, the references that keep an object from being
 * deleted, and versions, are not this class's. Instances are immutable and thread-safe as far as their context is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class JsonEditApplier implements EditApplier {

    /**
     * The context of documents stored whole, with created documents given stable ids that count up from
     * {@code 00000000-0000-7000-8000-000000000001} in the order of the call.
     */
    @NotNull
    public static final Context WHOLE = new Whole();

    /**
     * The node factory.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Tells parted documents apart and names created ones.
     */
    @NotNull
    private final Context context;

    /**
     * Creates an applier.
     *
     * @param context tells parted documents apart and names created ones
     * @throws NullPointerException if {@code context} is {@code null}
     */
    public JsonEditApplier(@NotNull final Context context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Applies edits; see the class comment for each kind.
     *
     * @param documents the documents the edits may touch, as JSON by reference
     * @param edits     the edits in order
     * @return the documents after the edits and the outcome of each edit
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    @Override
    public Applied apply(@NotNull final Map<DocumentRef, JsonNode> documents, @NotNull final List<Edit> edits) {
        Objects.requireNonNull(documents, "documents");
        Objects.requireNonNull(edits, "edits");
        final Map<DocumentRef, JsonNode> working = new LinkedHashMap<>();
        documents.forEach((ref, content) -> working.put(Objects.requireNonNull(ref, "document"),
                Objects.requireNonNull(content, "content").deepCopy()));
        final List<Outcome> outcomes = new ArrayList<>(edits.size());
        int created = 0;
        for (final Edit edit : edits) {
            final Outcome outcome = switch (Objects.requireNonNull(edit, "edit")) {
                case final Edit.PathEdit path -> this.path(working, path);
                case final Edit.ObjectEdit object -> this.object(working, object);
                case final Edit.CellEdit cell -> this.cell(working, cell);
                case final Edit.DocumentEdit document -> {
                    if (document.action().creates()) {
                        created++;
                    }
                    yield this.document(working, document, created);
                }
            };
            outcomes.add(outcome);
        }
        return new Applied(working, outcomes);
    }

    /**
     * Applies a path edit.
     *
     * @param documents the working documents
     * @param edit      the edit
     * @return the outcome
     */
    @NotNull
    private Outcome path(@NotNull final Map<DocumentRef, JsonNode> documents, @NotNull final Edit.PathEdit edit) {
        final JsonNode content = documents.get(edit.document());
        final List<DocumentPath.Segment> segments = edit.path().segments();
        if (content == null || (this.context.parts(edit.document()) != null
                && !segments.getFirst().element() && segments.getFirst().name().equals(DocumentParts.PARTS))) {
            return new Outcome(edit, Kind.REFUSED, null);
        }
        JsonNode container = content;
        for (int index = 0; index < segments.size() - 1; index++) {
            final JsonNode next = child(container, segments.get(index));
            if (next == null) {
                return new Outcome(edit, Kind.REFUSED, null);
            }
            container = next;
        }
        final DocumentPath.Segment last = segments.getLast();
        final boolean renamesElement = !last.element() && last.name().equals("id") && segments.size() >= 2
                && segments.get(segments.size() - 2).element();
        if (last.element() ? !isIdArray(container) : !container.isObject()) {
            return new Outcome(edit, Kind.REFUSED, null);
        }
        final JsonNode current = child(container, last);
        if (renamesElement) {
            return new Outcome(edit, Kind.REFUSED, copy(current));
        }
        if (samePathValue(current, edit.value())) {
            return new Outcome(edit, Kind.ALREADY, copy(current));
        }
        if (!samePathValue(current, edit.base())) {
            return new Outcome(edit, Kind.REFUSED, copy(current));
        }
        if (last.element()) {
            final ArrayNode array = (ArrayNode) container;
            final JsonNode value = edit.value();
            if (value != null && !(value.isObject() && value.path("id").isString()
                    && value.get("id").stringValue().equals(last.name()))) {
                return new Outcome(edit, Kind.REFUSED, copy(current));
            }
            final int at = indexOf(array, last.name());
            if (value == null) {
                array.remove(at);
            } else if (at < 0) {
                array.add(value.deepCopy());
            } else {
                array.set(at, value.deepCopy());
            }
        } else {
            final ObjectNode object = (ObjectNode) container;
            if (edit.value() == null) {
                object.remove(last.name());
            } else {
                object.set(last.name(), edit.value().deepCopy());
            }
        }
        return new Outcome(edit, Kind.APPLIED, copy(current));
    }

    /**
     * Applies an object edit.
     *
     * @param documents the working documents
     * @param edit      the edit
     * @return the outcome
     */
    @NotNull
    private Outcome object(@NotNull final Map<DocumentRef, JsonNode> documents, @NotNull final Edit.ObjectEdit edit) {
        final JsonNode content = documents.get(edit.document());
        final DocumentParts<?, ?> parts = this.context.parts(edit.document());
        final Optional<PartKind<?>> found = parts == null ? Optional.empty() : parts.kind(edit.part());
        if (!(content instanceof final ObjectNode whole) || found.isEmpty() || !ObjectSet.isObjectKind(found.get())
                || !Grid.isLayerId(edit.layer()) || !StableIds.isValid(edit.id())) {
            return new Outcome(edit, Kind.REFUSED, null);
        }
        @SuppressWarnings("unchecked")
        final PartKind<? extends ObjectBucket<?>> kind = (PartKind<? extends ObjectBucket<?>>) found.get();
        final ObjectNode stored = partsOf(whole);
        final String prefix = edit.part() + "/" + edit.layer() + "/";
        String from = null;
        ObjectNode before = null;
        for (final Map.Entry<String, JsonNode> bucket : stored.properties()) {
            if (bucket.getKey().startsWith(prefix) && bucket.getValue().get(edit.id()) instanceof final ObjectNode o) {
                from = bucket.getKey();
                before = o;
                break;
            }
        }
        final JsonNode head = whole.path(DocumentParts.HEAD);
        final ObjectNode after;
        switch (edit.action()) {
            case CREATE -> {
                if (before != null) {
                    return new Outcome(edit, sameObject(before, edit.content()) ? Kind.ALREADY : Kind.REFUSED,
                            before.deepCopy());
                }
                final DataResult<Stamped<JsonNode, JsonNode>> stamped = parts.stampObject(head, edit.part(),
                        edit.layer(), edit.id(), Objects.requireNonNull(edit.content()).deepCopy());
                if (stamped.isError()
                        || !(stamped.result().orElseThrow().object() instanceof final ObjectNode object)) {
                    return new Outcome(edit, Kind.REFUSED, null);
                }
                if (!stamped.result().orElseThrow().head().equals(head)) {
                    whole.set(DocumentParts.HEAD, stamped.result().orElseThrow().head().deepCopy());
                }
                after = object;
            }
            case DELETE -> {
                if (before == null) {
                    return new Outcome(edit, Kind.ALREADY, null);
                }
                if (!sameObject(before, edit.base())) {
                    return new Outcome(edit, Kind.REFUSED, before.deepCopy());
                }
                after = null;
            }
            default -> {
                if (before == null) {
                    return new Outcome(edit, Kind.REFUSED, null);
                }
                final JsonNode changes = Objects.requireNonNull(edit.content());
                for (final Map.Entry<String, JsonNode> seen : Objects.requireNonNull(edit.base()).properties()) {
                    final JsonNode now = before.get(seen.getKey());
                    if (!sameObject(now, seen.getValue()) && !sameObject(now, changes.get(seen.getKey()))) {
                        return new Outcome(edit, Kind.REFUSED, before.deepCopy());
                    }
                }
                boolean already = true;
                after = before.deepCopy();
                for (final Map.Entry<String, JsonNode> change : changes.properties()) {
                    already &= sameObject(before.get(change.getKey()), change.getValue());
                    if (change.getValue().isNull()) {
                        after.remove(change.getKey());
                    } else {
                        after.set(change.getKey(), change.getValue().deepCopy());
                    }
                }
                if (already) {
                    return new Outcome(edit, Kind.ALREADY, before.deepCopy());
                }
            }
        }
        String to = null;
        if (after != null) {
            final Optional<Anchored> anchor = parts.anchorOf(edit.part(), edit.id(), after);
            if (anchor.isEmpty() || !ObjectSet.isPosition(anchor.get().x())
                    || !ObjectSet.isPosition(anchor.get().y())) {
                return new Outcome(edit, Kind.REFUSED, before == null ? null : before.deepCopy());
            }
            if (edit.action() == Edit.ObjectAction.MOVE
                    && (anchor.get().x() != edit.content().path("x").doubleValue()
                    || anchor.get().y() != edit.content().path("y").doubleValue())) {
                return new Outcome(edit, Kind.REFUSED, before.deepCopy());
            }
            try {
                to = ObjectSet.key(kind, edit.layer(), ObjectSet.bucketOf(anchor.get().x()),
                        ObjectSet.bucketOf(anchor.get().y())).value();
            } catch (final IllegalArgumentException outside) {
                return new Outcome(edit, Kind.REFUSED, before == null ? null : before.deepCopy());
            }
        }
        final JsonNode currentHead = whole.path(DocumentParts.HEAD);
        if (parts.checkObject(currentHead, edit.part(), edit.layer(), edit.id(), before, after).isPresent()) {
            if (edit.action() == Edit.ObjectAction.CREATE && !currentHead.equals(head)) {
                whole.set(DocumentParts.HEAD, head);
            }
            return new Outcome(edit, Kind.REFUSED, before == null ? null : before.deepCopy());
        }
        final JsonNode previous = before == null ? null : before.deepCopy();
        if (from != null) {
            final ObjectNode bucket = (ObjectNode) stored.get(from);
            bucket.remove(edit.id());
            if (bucket.isEmpty()) {
                stored.remove(from);
            }
        }
        if (to != null) {
            final JsonNode bucket = stored.get(to);
            final ObjectNode target = bucket instanceof final ObjectNode object ? object : NODES.objectNode();
            target.set(edit.id(), after);
            stored.set(to, sorted(target));
        }
        return new Outcome(edit, Kind.APPLIED, previous);
    }

    /**
     * Applies a cell edit.
     *
     * @param documents the working documents
     * @param edit      the edit
     * @return the outcome
     */
    @NotNull
    private Outcome cell(@NotNull final Map<DocumentRef, JsonNode> documents, @NotNull final Edit.CellEdit edit) {
        final JsonNode content = documents.get(edit.document());
        final DocumentParts<?, ?> parts = this.context.parts(edit.document());
        final Optional<PartKind<?>> found = parts == null ? Optional.empty() : parts.kind(edit.part());
        final int bound = Grid.MAX_COORDINATE;
        if (!(content instanceof final ObjectNode whole) || found.isEmpty() || !Grid.isGridKind(found.get())
                || !Grid.isLayerId(edit.layer()) || edit.x() < -bound || edit.x() >= bound || edit.y() < -bound
                || edit.y() >= bound) {
            return new Outcome(edit, Kind.REFUSED, null);
        }
        @SuppressWarnings("unchecked")
        final PartKind<GridChunk> kind = (PartKind<GridChunk>) found.get();
        final ObjectNode stored = partsOf(whole);
        final String key = Grid.key(kind, edit.layer(), Math.floorDiv(edit.x(), GridChunk.SIZE),
                Math.floorDiv(edit.y(), GridChunk.SIZE)).value();
        final JsonNode chunk = stored.get(key);
        final int[] values = chunk != null && chunk.path("cells").isString()
                ? GridChunk.valuesOf(chunk.get("cells").stringValue()) : new int[GridChunk.CELLS];
        final int index = Math.floorMod(edit.y(), GridChunk.SIZE) * GridChunk.SIZE
                + Math.floorMod(edit.x(), GridChunk.SIZE);
        final long current = Integer.toUnsignedLong(values[index]);
        final JsonNode was = NODES.numberNode(current);
        if (parts.checkGrid(whole.path(DocumentParts.HEAD), edit.part(), new GridEdit(edit.layer(), edit.x(),
                edit.y(), edit.x(), edit.y(), 1, List.of(edit.value()))).isPresent()) {
            return new Outcome(edit, Kind.REFUSED, was);
        }
        if (current == edit.value()) {
            return new Outcome(edit, Kind.ALREADY, was);
        }
        values[index] = (int) edit.value();
        if (GridChunk.hasCells(values)) {
            stored.set(key, NODES.objectNode().put("cells", GridChunk.of(values).cells()));
        } else {
            stored.remove(key);
        }
        return new Outcome(edit, Kind.APPLIED, was);
    }

    /**
     * Applies a document edit.
     *
     * @param documents the working documents
     * @param edit      the edit
     * @param index     the number of creations so far in the call, this one included
     * @return the outcome
     */
    @NotNull
    private Outcome document(@NotNull final Map<DocumentRef, JsonNode> documents,
                             @NotNull final Edit.DocumentEdit edit,
                             final int index) {
        return switch (edit.action()) {
            case CREATE -> {
                final DocumentRef ref = edit.document() != null ? edit.document()
                        : Objects.requireNonNull(this.context.created(edit, index), "created");
                if (documents.containsKey(ref)) {
                    yield new Outcome(edit, Kind.REFUSED, null);
                }
                documents.put(ref, Objects.requireNonNull(edit.content()).deepCopy());
                yield new Outcome(edit, Kind.APPLIED, null);
            }
            case CREATE_ONCE -> {
                final DocumentRef ref = Objects.requireNonNull(edit.document());
                if (documents.containsKey(ref)) {
                    yield new Outcome(edit, Kind.ALREADY, null);
                }
                documents.put(ref, Objects.requireNonNull(edit.content()).deepCopy());
                yield new Outcome(edit, Kind.APPLIED, null);
            }
            case DELETE -> {
                final JsonNode removed = documents.remove(Objects.requireNonNull(edit.document()));
                yield new Outcome(edit, removed == null ? Kind.ALREADY : Kind.APPLIED, removed);
            }
            case RENAME, MOVE -> documents.containsKey(Objects.requireNonNull(edit.document()))
                    ? new Outcome(edit, Kind.APPLIED, null) : new Outcome(edit, Kind.REFUSED, null);
        };
    }

    /**
     * Returns the parts object of a parted document's whole form, adding an empty one if it has none.
     *
     * @param whole the whole form
     * @return its parts, by key
     */
    @NotNull
    private static ObjectNode partsOf(@NotNull final ObjectNode whole) {
        if (whole.get(DocumentParts.PARTS) instanceof final ObjectNode parts) {
            return parts;
        }
        return whole.putObject(DocumentParts.PARTS);
    }

    /**
     * Returns a bucket with its objects sorted by id, as a stored bucket is.
     *
     * @param bucket the bucket
     * @return a sorted copy
     */
    @NotNull
    private static ObjectNode sorted(@NotNull final ObjectNode bucket) {
        final ObjectNode result = NODES.objectNode();
        bucket.propertyNames().stream().sorted().forEach(id -> result.set(id, bucket.get(id)));
        return result;
    }

    /**
     * Returns the value a segment names in a container.
     *
     * @param container the object or array
     * @param segment   the segment
     * @return the value, or {@code null} if there is none or the container does not fit the segment
     */
    @Nullable
    private static JsonNode child(@NotNull final JsonNode container, @NotNull final DocumentPath.Segment segment) {
        if (!segment.element()) {
            return container.isObject() ? container.get(segment.name()) : null;
        }
        if (!isIdArray(container)) {
            return null;
        }
        final int at = indexOf((ArrayNode) container, segment.name());
        return at < 0 ? null : container.get(at);
    }

    /**
     * Returns whether a value is an array whose elements are all objects with unique string ids, the only arrays a
     * path enters.
     *
     * @param value the value
     * @return {@code true} for such an array, the empty array included
     */
    private static boolean isIdArray(@NotNull final JsonNode value) {
        if (!value.isArray()) {
            return false;
        }
        final Set<String> ids = new HashSet<>();
        for (final JsonNode element : value) {
            if (!element.isObject() || !element.path("id").isString() || !ids.add(element.get("id").stringValue())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the position of the element with an id.
     *
     * @param array an array of objects with ids
     * @param id    the id
     * @return the index, or -1 if no element has the id
     */
    private static int indexOf(@NotNull final ArrayNode array, @NotNull final String id) {
        for (int index = 0; index < array.size(); index++) {
            if (array.get(index).path("id").stringValue("").equals(id) && array.get(index).path("id").isString()) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Copies a value for an outcome.
     *
     * @param value the value, or {@code null}
     * @return a deep copy, or {@code null}
     */
    @Nullable
    private static JsonNode copy(@Nullable final JsonNode value) {
        return value == null ? null : value.deepCopy();
    }

    /**
     * Compares two values at a path: absent equals only absent, numbers compare by value.
     *
     * @param left  a value, or {@code null} for none
     * @param right a value, or {@code null} for none
     * @return {@code true} if both are absent or equal
     */
    @Contract(pure = true)
    static boolean samePathValue(@Nullable final JsonNode left, @Nullable final JsonNode right) {
        if (left == null || right == null) {
            return left == null && right == null;
        }
        return sameJson(left, right, false);
    }

    /**
     * Compares two object properties as the live object operations do: absent and {@code null} are the same, numbers
     * compare by value.
     *
     * @param left  a value, or {@code null} for none
     * @param right a value, or {@code null} for none
     * @return {@code true} if both are absent or equal
     */
    @Contract(pure = true)
    static boolean sameObject(@Nullable final JsonNode left, @Nullable final JsonNode right) {
        final boolean leftAbsent = left == null || left.isNull() || left.isMissingNode();
        final boolean rightAbsent = right == null || right.isNull() || right.isMissingNode();
        if (leftAbsent || rightAbsent) {
            return leftAbsent && rightAbsent;
        }
        return sameJson(left, right, true);
    }

    /**
     * Compares two present values deeply, numbers by value.
     *
     * @param left       a value
     * @param right      a value
     * @param nullAbsent whether a {@code null} property equals a missing one inside objects
     * @return {@code true} if they are equal
     */
    private static boolean sameJson(@NotNull final JsonNode left, @NotNull final JsonNode right,
                                    final boolean nullAbsent) {
        if (left.isNumber() && right.isNumber()) {
            final BigDecimal a = decimal(left);
            final BigDecimal b = decimal(right);
            return (a != null && b != null) ? a.compareTo(b) == 0 : left.doubleValue() == right.doubleValue();
        }
        if (left.isObject() && right.isObject()) {
            final Set<String> names = new HashSet<>(left.propertyNames());
            names.addAll(right.propertyNames());
            for (final String name : names) {
                final JsonNode a = left.get(name);
                final JsonNode b = right.get(name);
                if (!(nullAbsent ? sameObject(a, b) : a != null && b != null && sameJson(a, b, false))) {
                    return false;
                }
            }
            return true;
        }
        if (left.isArray() && right.isArray()) {
            if (left.size() != right.size()) {
                return false;
            }
            for (int index = 0; index < left.size(); index++) {
                if (!sameJson(left.get(index), right.get(index), nullAbsent)) {
                    return false;
                }
            }
            return true;
        }
        return left.equals(right);
    }

    /**
     * Returns a number node's value as a decimal.
     *
     * @param number the number node
     * @return its value, or {@code null} if it is not finite
     */
    @Nullable
    private static BigDecimal decimal(@NotNull final JsonNode number) {
        if ((number.isDouble() || number.isFloat()) && !Double.isFinite(number.doubleValue())) {
            return null;
        }
        return number.decimalValue();
    }

    /**
     * The context of {@link #WHOLE}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Whole implements Context {

        /**
         * Creates the context.
         */
        Whole() {
        }

        /**
         * Returns {@code null}: every document is stored whole.
         *
         * @param document the document
         * @return {@code null}
         */
        @Nullable
        @Override
        public DocumentParts<?, ?> parts(@NotNull final DocumentRef document) {
            return null;
        }

        /**
         * Names a created document by its place in the call.
         *
         * @param creation the creation
         * @param index    the number of creations so far, from 1
         * @return the stable id whose last digits are the index in hexadecimal, such as
         *         {@code 00000000-0000-7000-8000-000000000001}
         */
        @NotNull
        @Override
        public DocumentRef created(@NotNull final Edit.DocumentEdit creation, final int index) {
            return DocumentRef.of(String.format("00000000-0000-7000-8000-%012x", index));
        }
    }

    /**
     * What the applier needs to know about the documents beyond their JSON.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Context {

        /**
         * Returns how a document is stored in parts.
         *
         * @param document the document
         * @return its declaration of parts, or {@code null} if it is stored whole
         */
        @Nullable
        DocumentParts<?, ?> parts(@NotNull final DocumentRef document);

        /**
         * Names a document a call creates.
         *
         * @param creation the creation
         * @param index    the number of creations in the call so far, this one included, from 1
         * @return the reference of the new document
         */
        @NotNull
        DocumentRef created(@NotNull final Edit.DocumentEdit creation, final int index);
    }
}
