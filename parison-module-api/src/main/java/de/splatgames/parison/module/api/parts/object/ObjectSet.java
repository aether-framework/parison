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

package de.splatgames.parison.module.api.parts.object;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.DataCodecs;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.internal.LayerIds;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A set of objects with stable ids, such as the objects of a map layer, stored as parts of a document in spatial
 * buckets of {@value #BUCKET_SIZE} by {@value #BUCKET_SIZE} units.
 *
 * <p>In the document value an object set is a typed field with this read and write API; in storage each bucket that
 * holds an object is one part, of a kind whose value type is {@link ObjectBucket}, under the key
 * {@code <kind>/<layer>/<bucket x>,<bucket y>}. An object lives in the bucket of its anchor ({@link Anchored}); moving
 * it across a bucket line moves it into another part but keeps its id. A client that shows one region loads only the
 * buckets around it.
 *
 * <h2>Usage</h2>
 * Declare the kind with {@link #kind(String, Class)}, write the set into the parts when the document value is split,
 * and read it back when it is assembled:
 * {@snippet lang=java id=objectSetSplit :
 * final ObjectSet<Pin> pins = new ObjectSet<>();
 * pins.put(StableIds.next(), new Pin("Well", 140.0, 62.0));
 * final PartedContent.Builder<SceneHead> content = PartedContent.builder(new SceneHead("Harbor", 64, 48));
 * pins.toParts(content, SceneParts.PINS, "markers");
 * final ObjectSet<Pin> read = ObjectSet.fromParts(content.build(), SceneParts.PINS, "markers");
 * }
 *
 * <h2>Ids and positions</h2>
 * Every object has a stable id ({@link StableIds}) that never changes, so references to it survive moves and renames.
 * An anchor is finite and lies within {@value #MAX_POSITION} units of the origin on both axes. The bucket of a
 * coordinate is the coordinate divided by {@value #BUCKET_SIZE}, rounded toward negative infinity.
 *
 * <h2>Data versions</h2>
 * Each bucket is a part and carries the data version it was written in. Fixes for the objects are registered in the
 * module's bootstrap under the kind's
 * {@linkplain PartKind#typeReference(DocumentType) type reference}; the fix receives one bucket, the object from id to
 * encoded object.
 *
 * <p>An object set is mutable and not thread-safe; keep it confined to one thread or copy it with {@link #copy()}.
 *
 * @param <O> the Java type of the objects
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ObjectBucket
 * @see Grid
 */
public final class ObjectSet<O extends Anchored> {

    /**
     * The side of a bucket, in the units of the anchors: 512, sixteen tiles of 32 pixels or 32 tiles of 16.
     */
    public static final int BUCKET_SIZE = 512;

    /**
     * The bound of an anchor's coordinates: an anchor lies within this many units of the origin on both axes.
     */
    public static final double MAX_POSITION = 1L << 31;

    /**
     * What the last segment of a bucket's key looks like.
     */
    @NotNull
    private static final Pattern BUCKET = Pattern.compile("(-?[0-9]{1,8}),(-?[0-9]{1,8})");

    /**
     * The objects by id, sorted by id.
     */
    @NotNull
    private final SortedMap<String, O> objects = new TreeMap<>();

    /**
     * Creates an empty set.
     */
    public ObjectSet() {
    }

    /**
     * Returns a part kind whose parts are buckets of objects of a record type, with a codec derived from the record.
     *
     * @param <O>  the Java type of the objects
     * @param name the kind's name, the first segment of every bucket's key
     * @param type the objects' type, a public record with the components {@code double x} and {@code double y}
     * @return the kind, with {@link ObjectBucket} as its value type
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the name is not a valid kind name, or the type is not a public record a
     *                                  codec could be derived from
     */
    @NotNull
    @Contract("_, _ -> new")
    @SuppressWarnings("unchecked")
    public static <O extends Anchored> PartKind<ObjectBucket<O>> kind(@NotNull final String name,
                                                                     @NotNull final Class<O> type) {
        Objects.requireNonNull(type, "type");
        if (!type.isRecord()) {
            throw new IllegalArgumentException("Object kind \"" + name + "\": " + type.getName() + " is not a record a "
                    + "codec could be derived from; pass a codec with ObjectSet.kind(name, codec)");
        }
        return kind(name, (Codec<O>) (Codec<?>) RecordCodecs.derive(type.asSubclass(Record.class)));
    }

    /**
     * Returns a part kind whose parts are buckets of objects with a declared codec.
     *
     * @param <O>   the Java type of the objects
     * @param name  the kind's name, the first segment of every bucket's key
     * @param codec encodes and decodes one object; its encoded form is a JSON object with the anchor as the numbers
     *              {@code x} and {@code y}
     * @return the kind, with {@link ObjectBucket} as its value type
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the name is not a valid kind name
     */
    @NotNull
    @Contract("_, _ -> new")
    @SuppressWarnings("unchecked")
    public static <O extends Anchored> PartKind<ObjectBucket<O>> kind(@NotNull final String name,
                                                                     @NotNull final Codec<O> codec) {
        Objects.requireNonNull(codec, "codec");
        final Codec<ObjectBucket<O>> bucket = DataCodecs.stringMap(codec).comapFlatMap(ObjectSet::bucket,
                ObjectBucket::objects);
        return PartKind.of(name, (Class<ObjectBucket<O>>) (Class<?>) ObjectBucket.class, bucket);
    }

    /**
     * Tells whether a part kind holds buckets of objects.
     *
     * @param kind the kind
     * @return {@code true} if its value type is {@link ObjectBucket}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isObjectKind(@NotNull final PartKind<?> kind) {
        return Objects.requireNonNull(kind, "kind").valueType() == ObjectBucket.class;
    }

    /**
     * Tells whether a number can be a coordinate of an anchor.
     *
     * @param value the number
     * @return {@code true} if it is finite and lies within {@value #MAX_POSITION} of zero
     */
    @Contract(pure = true)
    public static boolean isPosition(final double value) {
        return Double.isFinite(value) && Math.abs(value) <= MAX_POSITION;
    }

    /**
     * Returns the bucket of a coordinate.
     *
     * @param position a coordinate of an anchor
     * @return the bucket's column or row
     * @throws IllegalArgumentException if the coordinate is not a valid position
     */
    @Contract(pure = true)
    public static int bucketOf(final double position) {
        if (!isPosition(position)) {
            throw new IllegalArgumentException(position + " is no position; an anchor is finite and lies within "
                    + MAX_POSITION + " units of the origin");
        }
        return (int) Math.floor(position / BUCKET_SIZE);
    }

    /**
     * Returns the key of one bucket.
     *
     * @param kind    the object kind
     * @param layer   the layer, as for a {@link Grid}
     * @param bucketX the bucket's column
     * @param bucketY the bucket's row
     * @return the key {@code <kind>/<layer>/<bucketX>,<bucketY>}
     * @throws NullPointerException     if {@code kind} or {@code layer} is {@code null}
     * @throws IllegalArgumentException if the layer id is invalid or a bucket coordinate is out of bounds
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static PartKey key(@NotNull final PartKind<? extends ObjectBucket<?>> kind,
                              @NotNull final String layer,
                              final int bucketX,
                              final int bucketY) {
        Objects.requireNonNull(kind, "kind");
        LayerIds.require(layer);
        final int bound = (int) (MAX_POSITION / BUCKET_SIZE);
        if (bucketX < -bound || bucketX > bound || bucketY < -bound || bucketY > bound) {
            throw new IllegalArgumentException("The bucket " + bucketX + "," + bucketY + " lies outside the set, whose "
                    + "bucket coordinates lie in [" + -bound + ", " + bound + "]");
        }
        return kind.key(layer, bucketX + "," + bucketY);
    }

    /**
     * Returns the bucket coordinates a key names.
     *
     * @param key   the key of a part
     * @param kind  the object kind
     * @param layer the layer
     * @return the column and row of the bucket, or {@code null} if the key is not one of the layer's buckets
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static int[] bucketOf(@NotNull final PartKey key,
                                 @NotNull final PartKind<? extends ObjectBucket<?>> kind,
                                 @NotNull final String layer) {
        final String prefix = Objects.requireNonNull(kind, "kind").name() + "/" + Objects.requireNonNull(layer,
                "layer") + "/";
        final String value = Objects.requireNonNull(key, "key").value();
        if (!value.startsWith(prefix)) {
            return null;
        }
        final Matcher matcher = BUCKET.matcher(value.substring(prefix.length()));
        if (!matcher.matches()) {
            return null;
        }
        final int bucketX = Integer.parseInt(matcher.group(1));
        final int bucketY = Integer.parseInt(matcher.group(2));
        final int bound = (int) (MAX_POSITION / BUCKET_SIZE);
        return bucketX < -bound || bucketX > bound || bucketY < -bound || bucketY > bound ? null
                : new int[] {bucketX, bucketY};
    }

    /**
     * Reads one layer of an object kind from parted content.
     *
     * <p>Every object of the layer's buckets is read, whatever bucket it was stored in, so objects that a save put
     * into the wrong bucket are not lost; {@link #toParts} files them correctly again.
     *
     * @param <O>     the Java type of the objects
     * @param content the head and parts
     * @param kind    the object kind
     * @param layer   the layer
     * @return a new set with the layer's objects
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the layer id is invalid, or two buckets hold the same id
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <O extends Anchored> ObjectSet<O> fromParts(@NotNull final PartedContent<?> content,
                                                              @NotNull final PartKind<ObjectBucket<O>> kind,
                                                              @NotNull final String layer) {
        Objects.requireNonNull(content, "content");
        LayerIds.require(layer);
        final ObjectSet<O> set = new ObjectSet<>();
        for (final Map.Entry<PartKey, ObjectBucket<O>> entry : content.parts(kind).entrySet()) {
            if (bucketOf(entry.getKey(), kind, layer) == null) {
                continue;
            }
            for (final Map.Entry<String, O> object : entry.getValue().objects().entrySet()) {
                if (set.objects.put(object.getKey(), object.getValue()) != null) {
                    throw new IllegalArgumentException("The object " + object.getKey() + " is stored in two buckets "
                            + "of the layer " + layer);
                }
            }
        }
        return set;
    }

    /**
     * Writes the set into parted content as one layer of an object kind, one part per bucket that holds an object.
     *
     * @param content the builder of the head and parts
     * @param kind    the object kind, which the document's declaration must add
     * @param layer   the layer
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the layer id is invalid, or a part of one of the buckets was added already
     */
    public void toParts(@NotNull final PartedContent.Builder<?> content,
                        @NotNull final PartKind<ObjectBucket<O>> kind,
                        @NotNull final String layer) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(kind, "kind");
        LayerIds.require(layer);
        final SortedMap<PartKey, SortedMap<String, O>> buckets = new TreeMap<>();
        for (final Map.Entry<String, O> entry : this.objects.entrySet()) {
            final O object = entry.getValue();
            buckets.computeIfAbsent(key(kind, layer, bucketOf(object.x()), bucketOf(object.y())),
                    ignored -> new TreeMap<>()).put(entry.getKey(), object);
        }
        for (final Map.Entry<PartKey, SortedMap<String, O>> entry : buckets.entrySet()) {
            content.part(kind, entry.getKey(), new ObjectBucket<>(entry.getValue()));
        }
    }

    /**
     * Returns one object.
     *
     * @param id the object's id
     * @return the object, or empty if the set has none with this id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<O> find(@NotNull final String id) {
        return Optional.ofNullable(this.objects.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Adds an object or replaces the one with the same id.
     *
     * @param id     the object's stable id
     * @param object the object
     * @return the object replaced, or empty if the id was new
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id, or the anchor is not a valid position
     */
    @NotNull
    public Optional<O> put(@NotNull final String id, @NotNull final O object) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(object, "object");
        if (!StableIds.isValid(id)) {
            throw new IllegalArgumentException("\"" + id + "\" is no stable id; give each object one from "
                    + "StableIds.next()");
        }
        bucketOf(object.x());
        bucketOf(object.y());
        return Optional.ofNullable(this.objects.put(id, object));
    }

    /**
     * Removes an object.
     *
     * @param id the object's id
     * @return the object removed, or empty if the set had none with this id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<O> remove(@NotNull final String id) {
        return Optional.ofNullable(this.objects.remove(Objects.requireNonNull(id, "id")));
    }

    /**
     * Returns the objects.
     *
     * @return a view of the objects by id, sorted by id, that follows later changes
     */
    @NotNull
    @Unmodifiable
    public SortedMap<String, O> objects() {
        return Collections.unmodifiableSortedMap(this.objects);
    }

    /**
     * Returns the number of objects.
     *
     * @return the number of objects
     */
    @Contract(pure = true)
    public int size() {
        return this.objects.size();
    }

    /**
     * Tells whether the set has no objects.
     *
     * @return {@code true} if it has none
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.objects.isEmpty();
    }

    /**
     * Returns an independent copy; the objects themselves are shared, as they are immutable.
     *
     * @return a new set with the same objects
     */
    @NotNull
    @Contract("-> new")
    public ObjectSet<O> copy() {
        final ObjectSet<O> copy = new ObjectSet<>();
        copy.objects.putAll(this.objects);
        return copy;
    }

    /**
     * Compares the objects of two sets.
     *
     * @param other the other object
     * @return {@code true} if it is a set with equal objects under the same ids
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof ObjectSet<?> set && this.objects.equals(set.objects);
    }

    /**
     * Returns a hash code of the objects.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return this.objects.hashCode();
    }

    /**
     * Returns a bounded description.
     *
     * @return the number of objects
     */
    @NotNull
    @Override
    public String toString() {
        return "ObjectSet[" + this.objects.size() + " objects]";
    }

    /**
     * Builds a bucket for the codec.
     *
     * @param <O>     the Java type of the objects
     * @param objects the decoded objects by id
     * @return the bucket, or the error of an empty bucket, an invalid id or anchor
     */
    @NotNull
    private static <O extends Anchored> DataResult<ObjectBucket<O>> bucket(@NotNull final Map<String, O> objects) {
        try {
            return DataResult.success(new ObjectBucket<>(new TreeMap<>(objects)));
        } catch (final IllegalArgumentException exception) {
            return DataResult.error(exception.getMessage());
        }
    }
}
