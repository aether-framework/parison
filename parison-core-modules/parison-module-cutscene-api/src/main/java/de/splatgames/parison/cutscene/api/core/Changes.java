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
import de.splatgames.parison.world.api.effect.Effect;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What {@link CoreSteps#CHANGE} stores: what changes in the world.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Changes {

    /**
     * The known fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("effects", "lasts");

    /**
     * The codec: {@code {"effects": [...], "lasts": true}}.
     */
    @NotNull
    public static final Codec<Changes> CODEC = new StoredCodec<>("change", Changes::write, Changes::read);

    /**
     * What changes.
     */
    @NotNull
    @Unmodifiable
    private final List<Effect> effects;

    /**
     * Whether it outlives a memory.
     */
    private final boolean lasts;

    /**
     * What else was stored.
     */
    @NotNull
    private final StoredObject rest;

    /**
     * Creates the data.
     *
     * @param effects what changes
     * @param lasts   whether it outlives a memory
     * @param rest    what else was stored
     */
    private Changes(@NotNull final List<Effect> effects, final boolean lasts, @NotNull final StoredObject rest) {
        this.effects = effects;
        this.lasts = lasts;
        this.rest = rest;
    }

    /**
     * Returns the data for some changes.
     *
     * @param effects what changes, in order
     * @return the data
     * @throws NullPointerException if the list or an effect is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Changes of(@NotNull final List<Effect> effects) {
        return new Changes(List.copyOf(effects), false, StoredObject.empty(FIELDS));
    }

    /**
     * Returns these changes, outliving a memory or not.
     *
     * @param stays whether the game still knows them after the memory or the scene in another time they lie in
     * @return the copy
     */
    @NotNull
    @Contract("_ -> new")
    public Changes lasts(final boolean stays) {
        return new Changes(this.effects, stays, this.rest.without("lasts"));
    }

    /**
     * Returns what changes.
     *
     * @return the changes, in order
     */
    @NotNull
    @Unmodifiable
    public List<Effect> effects() {
        return this.effects;
    }

    /**
     * Tells whether the changes outlive a memory. Outside a memory and a scene in another time it says nothing.
     *
     * @return {@code true} if the game still knows them afterward
     */
    public boolean lasts() {
        return this.lasts;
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
     * Writes the data.
     *
     * @param changes the data
     * @return the JSON
     */
    @NotNull
    private static ObjectNode write(@NotNull final Changes changes) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.set("effects", StoredObject.encode(Effect.CODEC, changes.effects));
        if (changes.lasts) {
            node.put("lasts", true);
        }
        return changes.rest.write(node);
    }

    /**
     * Reads the data.
     *
     * @param node the JSON
     * @return the data
     * @throws IllegalArgumentException if it is malformed
     */
    @NotNull
    private static Changes read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        final Changes changes = new Changes(stored.takeList("effects", Effect.CODEC), stored.flag("lasts", false),
                stored);
        stored.requireReadable();
        return changes;
    }

    /**
     * Compares everything that is stored.
     *
     * @param other the other object
     * @return {@code true} if both say the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Changes that && write(this).equals(write(that));
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.effects.size(), this.lasts);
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
