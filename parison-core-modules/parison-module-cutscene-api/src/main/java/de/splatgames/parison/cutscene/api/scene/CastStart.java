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

package de.splatgames.parison.cutscene.api.scene;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.internal.StoredCodec;
import de.splatgames.parison.cutscene.api.internal.StoredObject;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Where somebody is when the scene starts: at a spot, where their day has them, or wherever the game has them. Who
 * has no start is not there yet and comes in with a step.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CastStart {

    /**
     * The known fields beside those of a spot.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("schedule", "wherever");

    /**
     * Where the schedule of the character has them at that time.
     */
    @NotNull
    public static final CastStart BY_DAY = new CastStart("schedule", null, StoredObject.empty(FIELDS));

    /**
     * Wherever the game has them, which nobody knows before; usual for the player.
     */
    @NotNull
    public static final CastStart WHEREVER = new CastStart("wherever", null, StoredObject.empty(FIELDS));

    /**
     * The codec: {@code {"schedule": true}}, {@code {"wherever": true}} or a {@link Spot}.
     */
    @NotNull
    public static final Codec<CastStart> CODEC = new StoredCodec<>("start of a cast member", CastStart::write,
            CastStart::read);

    /**
     * The field that is {@code true}, or {@code null} for a spot.
     */
    @Nullable
    private final String mark;

    /**
     * The spot, or {@code null}.
     */
    @Nullable
    private final Spot spot;

    /**
     * What else was stored.
     */
    @NotNull
    private final StoredObject rest;

    /**
     * Creates a start.
     *
     * @param mark the field that is {@code true}, or {@code null} for a spot
     * @param spot the spot, or {@code null}
     * @param rest what else was stored; empty for a spot, which keeps its own
     */
    private CastStart(@Nullable final String mark, @Nullable final Spot spot, @NotNull final StoredObject rest) {
        this.mark = mark;
        this.spot = spot;
        this.rest = rest;
    }

    /**
     * Returns the start at a spot.
     *
     * @param spot the spot
     * @return the start
     * @throws NullPointerException if {@code spot} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static CastStart at(@NotNull final Spot spot) {
        return new CastStart(null, Objects.requireNonNull(spot, "spot"), StoredObject.empty(FIELDS));
    }

    /**
     * Returns the spot.
     *
     * @return the spot, or empty if they start by their day or wherever they are
     */
    @NotNull
    public Optional<Spot> spot() {
        return Optional.ofNullable(this.spot);
    }

    /**
     * Tells whether they start where their schedule has them.
     *
     * @return {@code true} for {@link #BY_DAY}
     */
    public boolean isByDay() {
        return "schedule".equals(this.mark);
    }

    /**
     * Tells whether they start wherever the game has them.
     *
     * @return {@code true} for {@link #WHEREVER}
     */
    public boolean isWherever() {
        return "wherever".equals(this.mark);
    }

    /**
     * Writes a start.
     *
     * @param start the start
     * @return the JSON
     */
    @NotNull
    private static JsonNode write(@NotNull final CastStart start) {
        if (start.spot != null) {
            return StoredObject.encode(Spot.CODEC, start.spot);
        }
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put(start.mark, true);
        return start.rest.write(node);
    }

    /**
     * Reads a start.
     *
     * @param node the JSON
     * @return the start
     * @throws IllegalArgumentException if it is neither form or both
     */
    @NotNull
    private static CastStart read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        final boolean schedule = stored.flag("schedule", false);
        final boolean wherever = stored.flag("wherever", false);
        stored.requireReadable();
        if (!schedule && !wherever) {
            return at(Spot.CODEC.parse(JsonNodeOps.INSTANCE, node).getOrThrow(IllegalArgumentException::new));
        }
        if (schedule == wherever || stored.has("at")) {
            throw new IllegalArgumentException("somebody starts by their day, wherever they are or at a spot");
        }
        return new CastStart(schedule ? "schedule" : "wherever", null, stored);
    }

    /**
     * Compares everything that is stored.
     *
     * @param other the other object
     * @return {@code true} if both say the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final CastStart that && write(this).equals(write(that));
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.mark, this.spot);
    }

    /**
     * Returns the stored form, for messages and logs.
     *
     * @return the JSON
     */
    @NotNull
    @Override
    public String toString() {
        return write(this).toString();
    }
}
