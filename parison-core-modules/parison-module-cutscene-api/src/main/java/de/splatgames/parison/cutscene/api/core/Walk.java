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

package de.splatgames.parison.cutscene.api.core;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.internal.StoredCodec;
import de.splatgames.parison.cutscene.api.internal.StoredObject;
import de.splatgames.parison.cutscene.api.scene.Spot;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What {@link CoreSteps#WALK} stores: who walks where, how fast, and what happens when something is in the way.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Walk {

    /**
     * The rule "go around, and if there is no way around, appear at the goal", so that the scene always goes on.
     */
    @NotNull
    public static final String AROUND_OR_APPEAR = "around-or-appear";

    /**
     * The rule "stop where the way ends".
     */
    @NotNull
    public static final String STOP = "stop";

    /**
     * The known fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("who", "to", "pace", "blocked");

    /**
     * The codec: {@code {"who": ..., "to": ..., "pace": 48, "blocked": "stop"}}.
     */
    @NotNull
    public static final Codec<Walk> CODEC = new StoredCodec<>("walk", Walk::write, Walk::read);

    /**
     * The id of the cast member.
     */
    @NotNull
    private final String who;

    /**
     * Where they walk.
     */
    @NotNull
    private final Spot to;

    /**
     * The pace, or {@code null} for the usual one.
     */
    @Nullable
    private final Double pace;

    /**
     * The rule for a blocked way.
     */
    @NotNull
    private final String blocked;

    /**
     * What else was stored.
     */
    @NotNull
    private final StoredObject rest;

    /**
     * Creates a walk.
     *
     * @param who     the id of the cast member
     * @param to      where they walk
     * @param pace    the pace, or {@code null}
     * @param blocked the rule for a blocked way
     * @param rest    what else was stored
     */
    private Walk(@NotNull final String who, @NotNull final Spot to, @Nullable final Double pace,
                 @NotNull final String blocked, @NotNull final StoredObject rest) {
        this.who = who;
        this.to = to;
        this.pace = pace;
        this.blocked = blocked;
        this.rest = rest;
    }

    /**
     * Returns a walk at the usual pace that goes around what is in the way.
     *
     * @param who the id of the cast member
     * @param to  where they walk
     * @return the walk
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Walk of(@NotNull final String who, @NotNull final Spot to) {
        return new Walk(Objects.requireNonNull(who, "who"), Objects.requireNonNull(to, "to"), null, AROUND_OR_APPEAR,
                StoredObject.empty(FIELDS));
    }

    /**
     * Returns this walk at another pace.
     *
     * @param pixelsPerSecond the pace, more than 0
     * @return the copy
     * @throws IllegalArgumentException if the pace is not a number above 0
     */
    @NotNull
    @Contract("_ -> new")
    public Walk pace(final double pixelsPerSecond) {
        return new Walk(this.who, this.to, checked(pixelsPerSecond), this.blocked, this.rest.without("pace"));
    }

    /**
     * Returns this walk with another rule for a blocked way.
     *
     * @param rule the rule, such as {@link #STOP}
     * @return the copy
     * @throws NullPointerException if {@code rule} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Walk blocked(@NotNull final String rule) {
        return new Walk(this.who, this.to, this.pace, Objects.requireNonNull(rule, "rule"),
                this.rest.without("blocked"));
    }

    /**
     * Returns who walks.
     *
     * @return the id of the cast member
     */
    @NotNull
    public String who() {
        return this.who;
    }

    /**
     * Returns where they walk.
     *
     * @return the spot
     */
    @NotNull
    public Spot to() {
        return this.to;
    }

    /**
     * Returns the pace.
     *
     * @return pixels per second, or empty for the usual pace of the one who walks
     */
    @NotNull
    public OptionalDouble pace() {
        return this.pace == null ? OptionalDouble.empty() : OptionalDouble.of(this.pace);
    }

    /**
     * Returns the rule for a blocked way.
     *
     * @return the rule, {@link #AROUND_OR_APPEAR} unless somebody chose another; later versions add rules
     */
    @NotNull
    public String blocked() {
        return this.blocked;
    }

    /**
     * Returns the stored fields this version does not know.
     *
     * @return their names
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        return this.rest.unknownFields();
    }

    /**
     * Checks a pace.
     *
     * @param pixelsPerSecond the pace
     * @return the pace
     * @throws IllegalArgumentException if it is not a number above 0
     */
    private static double checked(final double pixelsPerSecond) {
        if (!(pixelsPerSecond > 0) || Double.isInfinite(pixelsPerSecond)) {
            throw new IllegalArgumentException("A pace is more than 0 pixels per second, not " + pixelsPerSecond);
        }
        return pixelsPerSecond;
    }

    /**
     * Writes a walk.
     *
     * @param walk the walk
     * @return the JSON
     */
    @NotNull
    private static ObjectNode write(@NotNull final Walk walk) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("who", walk.who);
        node.set("to", StoredObject.encode(Spot.CODEC, walk.to));
        if (walk.pace != null) {
            node.set("pace", StoredObject.number(walk.pace));
        }
        if (!walk.blocked.equals(AROUND_OR_APPEAR)) {
            node.put("blocked", walk.blocked);
        }
        return walk.rest.write(node);
    }

    /**
     * Reads a walk.
     *
     * @param node the JSON
     * @return the walk
     * @throws IllegalArgumentException if it is malformed
     */
    @NotNull
    private static Walk read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        final String who = stored.text("who");
        final Spot to = stored.take("to", Spot.CODEC);
        final OptionalDouble pace = stored.decimal("pace");
        final String blocked = Objects.requireNonNullElse(stored.text("blocked"), AROUND_OR_APPEAR);
        stored.requireReadable();
        if (who == null || to == null) {
            throw new IllegalArgumentException("a walk has \"who\" and \"to\"");
        }
        return new Walk(who, to, pace.isPresent() ? Double.valueOf(checked(pace.getAsDouble())) : null, blocked,
                stored);
    }

    /**
     * Compares everything that is stored.
     *
     * @param other the other object
     * @return {@code true} if both say the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Walk that && write(this).equals(write(that));
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.who, this.pace, this.blocked);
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
