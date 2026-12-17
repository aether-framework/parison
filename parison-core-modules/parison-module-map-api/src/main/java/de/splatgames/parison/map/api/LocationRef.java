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

package de.splatgames.parison.map.api;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.schema.ValueType;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A reference to a location: an object of a map that another module's records point at, such as the spot a character
 * stands on or the door a cutscene opens.
 *
 * <p>A module puts a {@code LocationRef} into its records and nothing else: its {@link #CODEC} is marked with
 * {@link MapApi#LOCATION_KIND}, so the core indexes every stored reference with the target
 * {@code <map document id>#<object id>}. "Used in" lists the documents that refer to a location, and a live delete of
 * the object on the map is refused as {@code in-use} while a document the person sees refers to it. The map is a
 * {@link DocumentRef} with its own mark, so an archive import points the reference at the map's new id.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=locationRef :
 * public record Schedule(String character, LocationRef morning, LocationRef evening) {
 *     public static final Codec<Schedule> CODEC = RecordCodecs.derive(Schedule.class);
 * }
 * }
 *
 * <h2>Stored form</h2>
 * <pre>{@code
 * {"map": {"document": "<map document id>"}, "object": "<object's stable id>"}
 * }</pre>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param map    the map document that holds the object
 * @param object the object's stable id, not blank, without a number sign
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Maps#location(LocationRef)
 * @see MapApi#LOCATION_KIND
 */
public record LocationRef(@NotNull DocumentRef map, @NotNull String object) {

    /**
     * The codec, marked with {@link MapApi#LOCATION_KIND} and the target {@link #target()}.
     */
    @NotNull
    public static final Codec<LocationRef> CODEC = MapApi.LOCATION_KIND.codec(
            RecordCodecs.derive(LocationRef.class), LocationRef::target);

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if the object id is blank or holds a number sign, or the target is longer
     *                                  than a reference allows
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LocationRef {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(object, "object");
        if (object.isBlank() || object.indexOf('#') >= 0) {
            throw new IllegalArgumentException("A location's object id is not blank and holds no number sign, unlike \""
                    + object + "\"");
        }
        if (map.id().indexOf('#') >= 0) {
            throw new IllegalArgumentException("A map document id holds no number sign, unlike \"" + map.id() + "\"");
        }
        if (map.id().length() + 1 + object.length() > ReferenceKind.MAX_TARGET_LENGTH) {
            throw new IllegalArgumentException("A location's target has at most "
                    + ReferenceKind.MAX_TARGET_LENGTH + " characters");
        }
    }

    /**
     * Returns a reference to an object of a map.
     *
     * @param mapId    the map document's id
     * @param objectId the object's stable id
     * @return the reference
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if an id breaks the rules of the components
     */
    @NotNull
    @Contract("_, _ -> new")
    public static LocationRef of(@NotNull final String mapId, @NotNull final String objectId) {
        return new LocationRef(DocumentRef.of(Objects.requireNonNull(mapId, "mapId")), objectId);
    }

    /**
     * Reads a target id, as the reference index and a {@link ValueType#LOCATION} property write it.
     *
     * @param target the target, {@code <map document id>#<object id>}
     * @return the reference, or empty if the text is no such target
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    public static Optional<LocationRef> parse(@NotNull final String target) {
        final int hash = Objects.requireNonNull(target, "target").indexOf('#');
        if (hash <= 0 || hash == target.length() - 1) {
            return Optional.empty();
        }
        try {
            return Optional.of(of(target.substring(0, hash), target.substring(hash + 1)));
        } catch (final IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    /**
     * Returns the target id the reference index keeps.
     *
     * @return {@code <map document id>#<object id>}
     */
    @NotNull
    @Contract(pure = true)
    public String target() {
        return this.map.id() + "#" + this.object;
    }

    /**
     * Writes the target.
     *
     * @return the target id
     */
    @NotNull
    @Override
    public String toString() {
        return this.target();
    }
}
