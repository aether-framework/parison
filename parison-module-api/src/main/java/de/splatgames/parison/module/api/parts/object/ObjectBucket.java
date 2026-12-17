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

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.parts.Anchored;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The stored form of one spatial bucket of an {@link ObjectSet}: the objects whose anchor lies in one square of
 * {@value ObjectSet#BUCKET_SIZE} by {@value ObjectSet#BUCKET_SIZE} units, by their stable ids.
 *
 * <p>As JSON a bucket is an object from id to the encoded object, sorted by id:
 * <pre>{@code {"019a0000-0000-7000-8000-000000000001": {"name": "Well", "x": 140.0, "y": 62.0}}}</pre>
 * so the content history records a change of one object, even of one of its properties, under its id. A bucket holds
 * at least one object; an empty bucket is not stored.
 *
 * <p>Instances are immutable and thread-safe as far as the objects are.
 *
 * @param <O>     the Java type of the objects
 * @param objects the objects by stable id, sorted by id
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ObjectSet
 */
public record ObjectBucket<O extends Anchored>(@NotNull @Unmodifiable SortedMap<String, O> objects) {

    /**
     * Checks the ids and copies the objects.
     *
     * @throws NullPointerException     if {@code objects}, an id or an object is {@code null}
     * @throws IllegalArgumentException if the bucket is empty, an id is not a stable id, or an anchor is not finite or
     *                                  lies too far out
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ObjectBucket {
        Objects.requireNonNull(objects, "objects");
        if (objects.isEmpty()) {
            throw new IllegalArgumentException("An object bucket holds at least one object; leave an empty one out");
        }
        final SortedMap<String, O> copy = new TreeMap<>();
        for (final Map.Entry<String, O> entry : objects.entrySet()) {
            final String id = Objects.requireNonNull(entry.getKey(), "id");
            if (!StableIds.isValid(id)) {
                throw new IllegalArgumentException("\"" + id + "\" is no stable id; give each object one from "
                        + "StableIds.next()");
            }
            final O object = Objects.requireNonNull(entry.getValue(), "object");
            if (!ObjectSet.isPosition(object.x()) || !ObjectSet.isPosition(object.y())) {
                throw new IllegalArgumentException("The object " + id + " is anchored at " + object.x() + ", "
                        + object.y() + "; an anchor is finite and lies within " + ObjectSet.MAX_POSITION
                        + " units of the origin");
            }
            copy.put(id, object);
        }
        objects = Collections.unmodifiableSortedMap(copy);
    }

    /**
     * Returns a bounded description.
     *
     * @return the number of objects
     */
    @NotNull
    @Override
    public String toString() {
        return "ObjectBucket[" + this.objects.size() + " objects]";
    }
}
