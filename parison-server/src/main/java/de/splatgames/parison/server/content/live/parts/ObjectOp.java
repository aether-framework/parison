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

package de.splatgames.parison.server.content.live.parts;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.Stamped;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.server.content.document.service.parts.LivePartsEdit;
import de.splatgames.parison.server.content.history.service.StrokeJournal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * One live edit of an object of an object set: {@code objects.create}, {@code objects.update},
 * {@code objects.move} or {@code objects.delete}.
 *
 * <p>The payload names the object kind ({@code part}), the layer, the object's stable {@code id} and optionally the
 * stroke. A creation carries the {@code object}, an update the {@code changes} (properties to set; {@code null} removes
 * one; the last update of a property wins), a move the new anchor {@code x} and {@code y}, which it writes to the
 * properties of those names. An object that crosses a bucket line moves from one part to another in the same save.
 * A created object is stamped by its kind's stamp first, and a head the stamp changed is written in the same save.
 *
 * <p>Where an object is stored comes from the {@link ObjectPlaces} index of its layer, built again from the stored
 * buckets whenever the document changed outside the live channel; so an id is unique in its layer, and an unknown id
 * costs a lookup, not a search. The bucket of an object is that of its anchor as the kind's codec reads it.
 *
 * <p>An update, a move and a deletion may carry a {@code base}: what the person saw of the object when they made the
 * edit. For an update and a move it holds the old value of every property the edit sets ({@code null} for one that was
 * not set); for a deletion it is the whole object. When a property the edit sets holds a value now that is neither
 * the one in the base nor the one the edit writes, someone else changed it meanwhile, and the edit is refused with the
 * reason {@code conflict} instead of writing over a value its author never saw; a deletion is refused the same way
 * when the object differs from the base in any property. Numbers are compared by value, so {@code 100} matches the
 * stored {@code 100.0}. An edit without a base is applied as before, the later update of a property winning.
 *
 * <p>An instance is used once, on the thread that applies it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ObjectOp {

    /**
     * How many buckets are read at a time while a layer is indexed.
     */
    private static final int INDEX_BATCH = 256;

    /**
     * The most other objects a deletion names as leaving with it, as many as a group the browser deletes at once.
     */
    static final int MAX_LEAVING = 4096;

    /**
     * What the edit does: {@code create}, {@code update}, {@code move} or {@code delete}.
     */
    @NotNull
    private final String action;

    /**
     * The object kind's name.
     */
    @NotNull
    private final String part;

    /**
     * The layer.
     */
    @NotNull
    private final String layer;

    /**
     * The object's id.
     */
    @NotNull
    private final String id;

    /**
     * The stroke the edit belongs to.
     */
    @NotNull
    private final String stroke;

    /**
     * The object of a creation, the changes of an update or the anchor of a move; {@code null} for a deletion.
     */
    @Nullable
    private final ObjectNode content;

    /**
     * The objects of the same document a deletion removes together with this one, its own id included: their own
     * references to the deleted object do not keep it.
     */
    @NotNull
    private final Set<String> leaving;

    /**
     * What the person saw of the object: the old values of the properties an update or a move sets, or the whole
     * object for a deletion; {@code null} when the payload carries none.
     */
    @Nullable
    private final ObjectNode base;

    /**
     * The bucket key the object was stored in, set by {@link #apply}; {@code null} for a creation.
     */
    @Nullable
    private String from;

    /**
     * The bucket key the object is stored in after the edit, set by {@link #apply}; {@code null} for a deletion.
     */
    @Nullable
    private String to;

    /**
     * The box of the anchors before and after: min x, min y, max x, max y.
     */
    @NotNull
    private final double[] box = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};

    /**
     * Creates an edit.
     *
     * @param action  what the edit does
     * @param part    the object kind's name
     * @param layer   the layer
     * @param id      the object's id
     * @param stroke  the stroke
     * @param content the object, changes or anchor
     * @param leaving the objects a deletion removes together with this one, its own id included
     * @param base    what the person saw of the object, or {@code null}
     */
    private ObjectOp(@NotNull final String action,
                     @NotNull final String part,
                     @NotNull final String layer,
                     @NotNull final String id,
                     @NotNull final String stroke,
                     @Nullable final ObjectNode content,
                     @NotNull final Set<String> leaving,
                     @Nullable final ObjectNode base) {
        this.action = action;
        this.part = part;
        this.layer = layer;
        this.id = id;
        this.stroke = stroke;
        this.content = content;
        this.leaving = leaving;
        this.base = base;
    }

    /**
     * Reads an edit from an operation's payload.
     *
     * @param kind          the operation's kind
     * @param data          the payload
     * @param defaultStroke the stroke id to use when the payload names none
     * @return the edit
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if the payload is malformed, its {@code base}
     *                                 included
     */
    @NotNull
    static ObjectOp parse(@NotNull final String kind,
                          @NotNull final JsonNode data,
                          @NotNull final String defaultStroke) {
        final String part = PartOps.text(data, "part");
        final String layer = PartOps.text(data, "layer");
        final String id = PartOps.text(data, "id");
        if (part == null || layer == null || !Grid.isLayerId(layer) || !StableIds.isValid(id)) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        final String stroke = PartOps.stroke(data, defaultStroke);
        final ObjectNode base = baseOf(data.get("base"));
        return switch (kind) {
            case PartOps.OBJECTS_CREATE -> new ObjectOp("create", part, layer, id, stroke, objectOf(data.get("object"),
                    false), Set.of(id), null);
            case PartOps.OBJECTS_UPDATE -> new ObjectOp("update", part, layer, id, stroke, objectOf(data.get("changes"),
                    true), Set.of(id), base);
            case PartOps.OBJECTS_MOVE -> {
                final ObjectNode anchor = JsonNodeFactory.instance.objectNode();
                anchor.put("x", position(data.get("x")));
                anchor.put("y", position(data.get("y")));
                yield new ObjectOp("move", part, layer, id, stroke, anchor, Set.of(id), base);
            }
            case PartOps.OBJECTS_DELETE -> new ObjectOp("delete", part, layer, id, stroke, null, leaving(id,
                    data.get("with")), base);
            default -> throw new LivePartsEdit.Rejection("invalid");
        };
    }

    /**
     * Reads the objects a deletion removes together with its own, from the payload's {@code with}: the stable ids of
     * the other objects of the same document the browser deletes in the same group, such as a selection or a cut.
     *
     * @param id   the deleted object's id
     * @param with the payload's {@code with}, or {@code null} for none
     * @return the ids, the deleted object's own included
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if {@code with} is no array of at most
     *                                 {@value #MAX_LEAVING} stable ids
     */
    @NotNull
    private static Set<String> leaving(@NotNull final String id, @Nullable final JsonNode with) {
        if (with == null || with.isNull()) {
            return Set.of(id);
        }
        if (!with.isArray() || with.size() > MAX_LEAVING) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        final Set<String> ids = new HashSet<>();
        ids.add(id);
        for (final JsonNode other : with) {
            final String text = other.isString() ? other.stringValue() : null;
            if (!StableIds.isValid(text)) {
                throw new LivePartsEdit.Rejection("invalid");
            }
            ids.add(text);
        }
        return Set.copyOf(ids);
    }

    /**
     * Applies the edit to the locked document's parts.
     *
     * @param context    the document
     * @param places     the index of the layers' objects
     * @param documentId the document
     * @return the new content of every bucket the edit changed; {@code null} removes a bucket that became empty
     * @throws LivePartsEdit.Rejection with the reason {@code unknown-part} if the document type has no such object
     *                                 kind, {@code exists} if a created id is taken in the layer, {@code gone} if the
     *                                 object to change does not exist, {@code invalid} if the object does not decode or
     *                                 a move does not land where asked, {@code conflict} if a property the edit
     *                                 sets, or for a deletion any property, changed since its {@code base},
     *                                 {@code in-use} if a guarded object
     *                                 that documents the person sees refer to is deleted, or the reason of
     *                                 the module's stamp or rule
     */
    @NotNull
    Map<String, JsonNode> apply(@NotNull final LivePartsEdit.Context context,
                                @NotNull final ObjectPlaces places,
                                @NotNull final UUID documentId) {
        final DocumentParts<?, ?> parts = context.parts();
        final Optional<PartKind<?>> found = parts.kind(this.part);
        if (found.isEmpty() || !ObjectSet.isObjectKind(found.get())) {
            throw new LivePartsEdit.Rejection("unknown-part");
        }
        @SuppressWarnings("unchecked")
        final PartKind<ObjectBucket<?>> kind = (PartKind<ObjectBucket<?>>) (PartKind<?>) found.get();
        final Map<String, String> index = this.index(context, places, documentId);
        final Map<String, ObjectNode> buckets = new TreeMap<>();
        final String known = index.get(this.id);
        ObjectNode before = null;
        if (this.action.equals("create")) {
            if (known != null) {
                throw new LivePartsEdit.Rejection("exists");
            }
        } else {
            if (known == null) {
                throw new LivePartsEdit.Rejection("gone");
            }
            final JsonNode stored = this.bucket(context, buckets, known).get(this.id);
            if (!(stored instanceof ObjectNode object)) {
                throw new IllegalStateException("The index of " + this.prefix() + " names the bucket " + known
                        + " for " + this.id + ", which does not hold it");
            }
            this.from = known;
            before = object;
            this.checkBase(before);
            this.widen(parts, before);
        }
        final ObjectNode after = switch (this.action) {
            case "create" -> this.stamp(context);
            case "delete" -> null;
            default -> {
                final ObjectNode changed = before.deepCopy();
                for (final Map.Entry<String, JsonNode> property : this.content().properties()) {
                    if (property.getValue().isNull()) {
                        changed.remove(property.getKey());
                    } else {
                        changed.set(property.getKey(), property.getValue());
                    }
                }
                yield changed;
            }
        };
        if (after != null) {
            final Anchored anchor = this.anchor(parts, after);
            if (this.action.equals("move") && (anchor.x() != this.content().path("x").doubleValue()
                    || anchor.y() != this.content().path("y").doubleValue())) {
                // The codec reads the anchor from other properties than x and y; a move cannot place such an object.
                throw new LivePartsEdit.Rejection("invalid");
            }
            this.widen(parts, after);
            this.to = ObjectSet.key(kind, this.layer, ObjectSet.bucketOf(anchor.x()), ObjectSet.bucketOf(anchor.y()))
                    .value();
        }
        if (after == null) {
            final Optional<ReferenceKind> guard = parts.guardOf(this.part);
            if (guard.isPresent() && context.referenced(guard.get().id(), documentId + "#" + this.id,
                    this.leaving)) {
                throw new LivePartsEdit.Rejection("in-use");
            }
        }
        final Optional<String> reason = parts.checkObject(context.head(), this.part, this.layer, this.id, before,
                after);
        if (reason.isPresent()) {
            throw new LivePartsEdit.Rejection(reason.get());
        }
        if (this.from != null) {
            this.bucket(context, buckets, this.from).remove(this.id);
        }
        if (this.to != null) {
            this.bucket(context, buckets, this.to).set(this.id, after);
        }
        final Map<String, JsonNode> result = new TreeMap<>();
        for (final Map.Entry<String, ObjectNode> bucket : buckets.entrySet()) {
            if (bucket.getKey().equals(this.from) || bucket.getKey().equals(this.to)) {
                result.put(bucket.getKey(), bucket.getValue().isEmpty() ? null : bucket.getValue());
            }
        }
        return result;
    }

    /**
     * Finds the object as it is stored now, for an operation that landed before and is answered again.
     *
     * @param context    the document
     * @param places     the index of object places
     * @param documentId the document's id
     * @return the object, or {@link NullNode} if it is gone
     */
    @NotNull
    JsonNode current(@NotNull final LivePartsEdit.Context context,
                     @NotNull final ObjectPlaces places,
                     @NotNull final UUID documentId) {
        final String known = this.index(context, places, documentId).get(this.id);
        final JsonNode stored = known == null ? null : this.bucket(context, new TreeMap<>(), known).get(this.id);
        return stored == null ? NullNode.getInstance() : stored;
    }

    /**
     * Returns the object a creation stores: the object sent, stamped by the kind's stamp, whose head, if the stamp
     * changed it, is written in the same save.
     *
     * @param context the document
     * @return the object to store
     * @throws LivePartsEdit.Rejection with the stamp's reason if the declaration refuses the creation
     */
    @NotNull
    private ObjectNode stamp(@NotNull final LivePartsEdit.Context context) {
        final ObjectNode sent = this.content().deepCopy();
        final Stamped<JsonNode, JsonNode> stamped = context.parts().stampObject(context.head(), this.part, this.layer,
                this.id, sent).getOrThrow(LivePartsEdit.Rejection::new);
        if (!(stamped.object() instanceof ObjectNode object)) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        if (!stamped.head().equals(context.head())) {
            context.writeHead(stamped.head());
        }
        return object;
    }

    /**
     * Returns the payload the other subscribers receive, without the stored object and the document's version, which
     * the caller adds.
     *
     * @return the payload
     */
    @NotNull
    ObjectNode payload() {
        final ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("part", this.part);
        data.put("layer", this.layer);
        data.put("id", this.id);
        data.put("stroke", this.stroke);
        return data;
    }

    /**
     * Returns the slice the stroke journal records.
     *
     * @return the slice: one object, within the box of its anchors before and after
     */
    @NotNull
    StrokeJournal.Slice slice() {
        return new StrokeJournal.Slice(this.stroke, this.action, this.part + "/" + this.layer, 1,
                (long) Math.floor(this.box[0]), (long) Math.floor(this.box[1]), (long) Math.ceil(this.box[2]),
                (long) Math.ceil(this.box[3]));
    }

    /**
     * Returns the object's id.
     *
     * @return the id
     */
    @NotNull
    String id() {
        return this.id;
    }

    /**
     * Returns the key prefix of the layer's buckets.
     *
     * @return {@code <kind>/<layer>/}
     */
    @NotNull
    String prefix() {
        return this.part + "/" + this.layer + "/";
    }

    /**
     * Returns the bucket the object is stored in after the edit.
     *
     * @return the bucket key, or {@code null} after a deletion
     */
    @Nullable
    String to() {
        return this.to;
    }

    /**
     * Returns the index of the layer, valid for the locked version, building it from the stored buckets if needed.
     *
     * @param context    the document
     * @param places     the index
     * @param documentId the document
     * @return the bucket key per object id
     * @throws IllegalStateException if two buckets of the layer hold one id
     */
    @NotNull
    private Map<String, String> index(@NotNull final LivePartsEdit.Context context,
                                      @NotNull final ObjectPlaces places,
                                      @NotNull final UUID documentId) {
        final Map<String, String> valid = places.find(documentId, this.prefix(), context.version());
        if (valid != null) {
            return valid;
        }
        final Map<String, String> built = new HashMap<>();
        final List<String> all = context.keys(this.prefix());
        for (int start = 0; start < all.size(); start += INDEX_BATCH) {
            final List<String> batch = new ArrayList<>(all.subList(start, Math.min(all.size(), start + INDEX_BATCH)));
            for (final Map.Entry<String, JsonNode> read : context.read(batch).entrySet()) {
                for (final Map.Entry<String, JsonNode> object : read.getValue().properties()) {
                    built.putIfAbsent(object.getKey(), read.getKey());
                }
            }
        }
        places.store(documentId, this.prefix(), context.version(), built);
        return built;
    }

    /**
     * Returns a bucket, reading it the first time it is asked for.
     *
     * @param context the document
     * @param buckets the buckets read so far
     * @param key     the bucket's key
     * @return the bucket's objects by id; empty for an absent bucket
     */
    @NotNull
    private ObjectNode bucket(@NotNull final LivePartsEdit.Context context,
                              @NotNull final Map<String, ObjectNode> buckets,
                              @NotNull final String key) {
        ObjectNode bucket = buckets.get(key);
        if (bucket == null) {
            final JsonNode stored = context.read(List.of(key)).get(key);
            bucket = stored instanceof ObjectNode object ? object.deepCopy() : JsonNodeFactory.instance.objectNode();
            buckets.put(key, bucket);
        }
        return bucket;
    }

    /**
     * Decodes an object with its kind's codec and returns its anchor.
     *
     * @param parts  the document type's parts
     * @param object the object
     * @return the decoded object
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if it does not decode
     */
    @NotNull
    private Anchored anchor(@NotNull final DocumentParts<?, ?> parts, @NotNull final ObjectNode object) {
        return parts.anchorOf(this.part, this.id, object).orElseThrow(() -> new LivePartsEdit.Rejection("invalid"));
    }

    /**
     * Widens the box by an object's anchor, if it decodes.
     *
     * @param parts  the document type's parts
     * @param object the object
     */
    private void widen(@NotNull final DocumentParts<?, ?> parts, @NotNull final ObjectNode object) {
        final Optional<Anchored> anchor = parts.anchorOf(this.part, this.id, object);
        if (anchor.isPresent()) {
            this.box[0] = Math.min(this.box[0], anchor.get().x());
            this.box[1] = Math.min(this.box[1], anchor.get().y());
            this.box[2] = Math.max(this.box[2], anchor.get().x());
            this.box[3] = Math.max(this.box[3], anchor.get().y());
        }
    }

    /**
     * Returns the object, changes or anchor of the edit.
     *
     * @return the content
     * @throws IllegalStateException for a deletion
     */
    @NotNull
    private ObjectNode content() {
        if (this.content == null) {
            throw new IllegalStateException("A deletion has no content");
        }
        return this.content;
    }

    /**
     * Refuses an update or move whose base does not name every property it writes. An agent's edit and an accepted
     * suggestion must say what they read of each property they write, so a property someone changed since is never
     * overwritten unseen; a person's own edit from the editor is not held to this.
     *
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if the base is missing or leaves out a property
     *                                 the edit writes
     */
    void requireNamedBase() {
        if (!this.action.equals("update") && !this.action.equals("move")) {
            return;
        }
        if (this.base == null) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        for (final String written : this.content().propertyNames()) {
            if (!this.base.has(written)) {
                throw new LivePartsEdit.Rejection("invalid");
            }
        }
    }

    /**
     * Refuses the edit when the object changed since the person saw it, see the type's description.
     *
     * @param stored the object as stored now
     * @throws LivePartsEdit.Rejection with the reason {@code conflict} if it changed where the edit would write
     */
    private void checkBase(@NotNull final ObjectNode stored) {
        if (this.base == null) {
            return;
        }
        if (this.action.equals("delete")) {
            if (!sameJson(stored, this.base)) {
                throw new LivePartsEdit.Rejection("conflict");
            }
            return;
        }
        for (final Map.Entry<String, JsonNode> seen : this.base.properties()) {
            final JsonNode now = stored.get(seen.getKey());
            if (!sameJson(now, seen.getValue()) && !sameJson(now, this.content().get(seen.getKey()))) {
                throw new LivePartsEdit.Rejection("conflict");
            }
        }
    }

    /**
     * Tells whether two JSON values are the same for a person: numbers by value, an absent value and {@code null}
     * alike, objects property by property whatever their order, arrays element by element.
     *
     * @param left  one value, {@code null} when absent
     * @param right the other, {@code null} when absent
     * @return {@code true} when they are the same
     */
    static boolean sameJson(@Nullable final JsonNode left, @Nullable final JsonNode right) {
        final boolean leftAbsent = left == null || left.isNull() || left.isMissingNode();
        final boolean rightAbsent = right == null || right.isNull() || right.isMissingNode();
        if (leftAbsent || rightAbsent) {
            return leftAbsent && rightAbsent;
        }
        if (left.isNumber() && right.isNumber()) {
            return left.decimalValue().compareTo(right.decimalValue()) == 0;
        }
        if (left.isObject() && right.isObject()) {
            final Set<String> names = new HashSet<>(left.propertyNames());
            names.addAll(right.propertyNames());
            for (final String name : names) {
                if (!sameJson(left.get(name), right.get(name))) {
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
                if (!sameJson(left.get(index), right.get(index))) {
                    return false;
                }
            }
            return true;
        }
        return left.equals(right);
    }

    /**
     * Reads the payload's {@code base}.
     *
     * @param node the payload's {@code base}, or {@code null} when absent
     * @return the base, or {@code null} when the payload carries none
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if it is no object
     */
    @Nullable
    private static ObjectNode baseOf(@Nullable final JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!(node instanceof ObjectNode object)) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        return object.deepCopy();
    }

    /**
     * Reads an object or a set of changes.
     *
     * @param node    the JSON value
     * @param changes whether it holds changes, which need at least one property
     * @return the object
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if it is no object
     */
    @NotNull
    private static ObjectNode objectOf(@Nullable final JsonNode node, final boolean changes) {
        if (!(node instanceof ObjectNode object) || (changes && object.isEmpty())) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        return object.deepCopy();
    }

    /**
     * Reads a coordinate of an anchor.
     *
     * @param node the JSON value
     * @return the coordinate
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if it is no valid position
     */
    private static double position(@Nullable final JsonNode node) {
        if (node == null || !node.isNumber() || !ObjectSet.isPosition(node.doubleValue())) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        return node.doubleValue();
    }
}
