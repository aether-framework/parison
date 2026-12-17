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

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * An index of the objects of object-set layers: in which bucket each object id is stored, exactly as of one version of
 * the document.
 *
 * <p>Live edits of objects look an id up here instead of reading the layer's buckets: whether a created id is taken
 * anywhere in the layer, and where an object to change is. An index is valid only for the document version it was
 * built or last updated at; any other change to the document, a save of parts over REST or a restore, raises the
 * version, and the next edit builds the layer's index again from the stored buckets, under the document's lock. So the
 * index can never be stale, and an unknown id costs one lookup.
 *
 * <p>Memory only, at most {@code maxEntries} ids for the whole server (262,144 by default, about nine large maps'
 * objects), whole layers dropped the least recently used first. The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ObjectPlaces {

    /**
     * The default bound of ids indexed for the whole server.
     */
    static final int MAX_ENTRIES = 262_144;

    /**
     * The indexed layers by document and key prefix {@code <kind>/<layer>/}, least recently used first.
     */
    @NotNull
    private final LinkedHashMap<String, Layer> layers = new LinkedHashMap<>(64, 0.75f, true);

    /**
     * The bound of ids indexed.
     */
    private final int maxEntries;

    /**
     * The ids indexed now.
     */
    private int entries;

    /**
     * Creates the index with the default bound.
     */
    @Autowired
    public ObjectPlaces() {
        this(MAX_ENTRIES);
    }

    /**
     * Creates the index with a bound of its own.
     *
     * @param maxEntries the bound of ids indexed for the whole server
     * @throws IllegalArgumentException if the bound is not positive
     */
    ObjectPlaces(final int maxEntries) {
        if (maxEntries < 1) {
            throw new IllegalArgumentException("The bound of indexed ids is positive");
        }
        this.maxEntries = maxEntries;
    }

    /**
     * Returns a layer's index, if it is valid for a document version.
     *
     * @param documentId the document
     * @param prefix     the layer's key prefix
     * @param version    the document's version
     * @return the bucket key per object id, not to be changed; {@code null} when the layer must be indexed again
     */
    @Nullable
    public synchronized Map<String, String> find(@NotNull final UUID documentId,
                                                 @NotNull final String prefix,
                                                 final long version) {
        final Layer layer = this.layers.get(documentId + "/" + prefix);
        return layer == null || layer.version != version ? null : layer.buckets;
    }

    /**
     * Stores a layer's index, built from the stored buckets at a document version.
     *
     * @param documentId the document
     * @param prefix     the layer's key prefix
     * @param version    the document's version
     * @param buckets    the bucket key per object id; taken over, not copied
     */
    public synchronized void store(@NotNull final UUID documentId,
                                   @NotNull final String prefix,
                                   final long version,
                                   @NotNull final Map<String, String> buckets) {
        final Layer old = this.layers.remove(documentId + "/" + prefix);
        if (old != null) {
            this.entries -= old.buckets.size();
        }
        this.layers.put(documentId + "/" + prefix, new Layer(version, buckets));
        this.entries += buckets.size();
        this.trim();
    }

    /**
     * Moves one object in a layer's index after a live edit raised the document's version.
     *
     * @param documentId the document
     * @param prefix     the layer's key prefix
     * @param before     the version the edit started from
     * @param after      the version after the edit
     * @param id         the object's id
     * @param bucket     the bucket it is stored in now, or {@code null} after a deletion
     */
    public synchronized void update(@NotNull final UUID documentId,
                                    @NotNull final String prefix,
                                    final long before,
                                    final long after,
                                    @NotNull final String id,
                                    @Nullable final String bucket) {
        final Layer layer = this.layers.get(documentId + "/" + prefix);
        if (layer == null || layer.version != before) {
            return;
        }
        final String old = bucket == null ? layer.buckets.remove(id) : layer.buckets.put(id, bucket);
        this.entries += (bucket == null ? 0 : 1) - (old == null ? 0 : 1);
        layer.version = after;
        this.trim();
    }

    /**
     * Forgets every layer of a document.
     *
     * @param documentId the document
     */
    public synchronized void forget(@NotNull final UUID documentId) {
        final Iterator<Map.Entry<String, Layer>> iterator = this.layers.entrySet().iterator();
        while (iterator.hasNext()) {
            final Map.Entry<String, Layer> entry = iterator.next();
            if (entry.getKey().startsWith(documentId + "/")) {
                this.entries -= entry.getValue().buckets.size();
                iterator.remove();
            }
        }
    }

    /**
     * Returns an index for the operations of one transaction that may still roll back.
     *
     * <p>The overlay finds the layers this index holds for committed versions, but keeps what it builds or changes to
     * itself: the versions a transaction passes through are not committed, and an index built from them must never
     * answer for a version that a later transaction commits with other content. Once the transaction committed, its
     * operations bring this index up to date through {@link #update}, one after the other, as each operation's own
     * transaction would have; if it rolled back, the overlay is simply dropped.
     *
     * @return a new overlay over this index
     */
    @NotNull
    public ObjectPlaces overlay() {
        return new Overlay(this);
    }

    /**
     * Drops whole layers, the least recently used first, until the ids fit the bound; the layer just used stays.
     */
    private void trim() {
        final Iterator<Map.Entry<String, Layer>> iterator = this.layers.entrySet().iterator();
        while (this.entries > this.maxEntries && this.layers.size() > 1 && iterator.hasNext()) {
            this.entries -= iterator.next().getValue().buckets.size();
            iterator.remove();
        }
    }

    /**
     * The index of one layer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Layer {

        /**
         * The bucket key per object id.
         */
        @NotNull
        private final Map<String, String> buckets;

        /**
         * The document version the index is exact for.
         */
        private long version;

        /**
         * Creates the index of a layer.
         *
         * @param version the document version
         * @param buckets the bucket key per object id
         */
        Layer(final long version, @NotNull final Map<String, String> buckets) {
            this.version = version;
            this.buckets = buckets instanceof HashMap<String, String> ? buckets : new HashMap<>(buckets);
        }
    }

    /**
     * An index that reads through to a shared one and keeps its own layers; see {@link #overlay()}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Overlay extends ObjectPlaces {

        /**
         * The shared index.
         */
        @NotNull
        private final ObjectPlaces shared;

        /**
         * The layers built or changed through the overlay, by document and prefix.
         */
        @NotNull
        private final Map<String, Layer> own = new HashMap<>();

        /**
         * Creates the overlay.
         *
         * @param shared the shared index
         */
        Overlay(@NotNull final ObjectPlaces shared) {
            super(MAX_ENTRIES);
            this.shared = shared;
        }

        /**
         * Returns the overlay's layer if it has one, else the shared index's.
         *
         * @param documentId the document
         * @param prefix     the layer's key prefix
         * @param version    the document version the index must be valid for
         * @return the bucket key per object id, or {@code null} if neither holds the layer for the version
         */
        @Nullable
        @Override
        public synchronized Map<String, String> find(@NotNull final UUID documentId,
                                                     @NotNull final String prefix,
                                                     final long version) {
            final Layer layer = this.own.get(documentId + "/" + prefix);
            if (layer != null) {
                return layer.version == version ? layer.buckets : null;
            }
            return this.shared.find(documentId, prefix, version);
        }

        /**
         * Keeps a layer in the overlay only.
         *
         * @param documentId the document
         * @param prefix     the layer's key prefix
         * @param version    the version the layer is valid for
         * @param buckets    the bucket key per object id
         */
        @Override
        public synchronized void store(@NotNull final UUID documentId,
                                       @NotNull final String prefix,
                                       final long version,
                                       @NotNull final Map<String, String> buckets) {
            this.own.put(documentId + "/" + prefix, new Layer(version, buckets));
        }

        /**
         * Moves a layer of the overlay on; the shared index is changed only after the commit.
         *
         * @param documentId the document
         * @param prefix     the layer's key prefix
         * @param before     the version the edit was made on
         * @param after      the version the edit produced
         * @param id         the object's id
         * @param bucket     the key of the bucket that holds the object now, or {@code null} after a deletion
         */
        @Override
        public synchronized void update(@NotNull final UUID documentId,
                                        @NotNull final String prefix,
                                        final long before,
                                        final long after,
                                        @NotNull final String id,
                                        @Nullable final String bucket) {
            final Layer layer = this.own.get(documentId + "/" + prefix);
            if (layer == null || layer.version != before) {
                return;
            }
            if (bucket == null) {
                layer.buckets.remove(id);
            } else {
                layer.buckets.put(id, bucket);
            }
            layer.version = after;
        }

        /**
         * Forgets the overlay's layers of a document.
         *
         * @param documentId the document
         */
        @Override
        public synchronized void forget(@NotNull final UUID documentId) {
            this.own.keySet().removeIf(key -> key.startsWith(documentId + "/"));
        }
    }
}
