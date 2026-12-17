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

package de.splatgames.parison.npc.api.speech;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.List;
import java.util.Map;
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
 * One answer the player can give: when it is offered, and what it changes in the game.
 *
 * <p>What the answer says is not part of it: the module that stores the choice names a {@link TextSlot} for it, and it
 * also says what happens afterward, for which it names the answer by its {@link #id()}. {@link Choice} shows an
 * example.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Answer {

    /**
     * The codec: {@code {"id": "yes", "when": {...}, "once": true, "effects": [...]}}, where {@code when} is left out
     * for an answer that is always offered, {@code once} for one that can be given again and {@code effects} for one
     * that changes nothing. What the condition and the changes name
     * counts as references of the document that holds the answer.
     */
    @NotNull
    public static final Codec<Answer> CODEC = new SpeechJson.Form<>("answer", Answer::write, Answer::read);

    /**
     * The id, which is unique in the choice.
     */
    @NotNull
    private final String id;

    /**
     * When the answer is offered.
     */
    @NotNull
    private final Condition when;

    /**
     * Whether the answer is gone once it was given.
     */
    private final boolean once;

    /**
     * What the answer changes.
     */
    @NotNull
    @Unmodifiable
    private final List<Effect> effects;

    /**
     * The fields this version does not know.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, JsonNode> unknown;

    /**
     * Creates an answer.
     *
     * @param builder what it holds
     */
    private Answer(@NotNull final Builder builder) {
        this.id = builder.id;
        this.when = builder.when;
        this.once = builder.once;
        this.effects = builder.effects;
        this.unknown = builder.unknown;
    }

    /**
     * Starts an answer.
     *
     * @param id the id, unique in the choice, in the form of a {@link PartId}; a new one comes from
     *           {@link de.splatgames.parison.module.api.StableIds}
     * @return a builder of an answer that is always offered, can be given again and changes nothing
     * @throws NullPointerException     if {@code id} is {@code null}
     * @throws IllegalArgumentException if the id has another form
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder builder(@NotNull final String id) {
        return new Builder(PartId.require(id, "an answer"), Map.of());
    }

    /**
     * Starts a changed copy of this answer, which keeps the fields this version does not know.
     *
     * @return a builder that holds what this answer holds
     */
    @NotNull
    @Contract("-> new")
    public Builder toBuilder() {
        return new Builder(this.id, this.unknown).when(this.when).once(this.once).effects(this.effects);
    }

    /**
     * Returns the id.
     *
     * @return the id, unique in the choice; it never changes, whatever the answer says
     */
    @NotNull
    public String id() {
        return this.id;
    }

    /**
     * Returns when the answer is offered.
     *
     * @return the condition, {@link Condition#ALWAYS} if the answer is always offered
     */
    @NotNull
    public Condition when() {
        return this.when;
    }

    /**
     * Tells whether the answer is no longer offered once the player has given it. The game remembers that; the module
     * that plays or exports the choice passes it on.
     *
     * @return {@code true} if it can be given only once, {@code false} if it can be given again
     */
    public boolean once() {
        return this.once;
    }

    /**
     * Returns what the answer changes in the game as soon as it is given.
     *
     * @return the changes, in the order they are applied; one may be of a kind this version does not know, see
     *         {@link Effect#isKnown()}
     */
    @NotNull
    @Unmodifiable
    public List<Effect> effects() {
        return this.effects;
    }

    /**
     * Returns the names of the fields this version does not know and only keeps.
     *
     * @return the names; empty for an answer this version understands entirely
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        return Set.copyOf(this.unknown.keySet());
    }

    /**
     * Writes an answer.
     *
     * @param answer the answer
     * @return its JSON
     * @throws IllegalArgumentException if the condition is nested too deeply to be stored
     */
    @NotNull
    private static JsonNode write(@NotNull final Answer answer) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("id", answer.id);
        if (!answer.when.equals(Condition.ALWAYS)) {
            node.set("when", SpeechJson.encode(Condition.CODEC, answer.when));
        }
        if (answer.once) {
            node.put("once", true);
        }
        if (!answer.effects.isEmpty()) {
            node.set("effects", SpeechJson.encode(Effect.CODEC, answer.effects));
        }
        return SpeechJson.keep(node, answer.unknown);
    }

    /**
     * Reads an answer.
     *
     * @param node the JSON
     * @return the answer
     * @throws IllegalArgumentException if the JSON is no answer
     */
    @NotNull
    private static Answer read(@NotNull final JsonNode node) {
        final Builder builder = new Builder(SpeechJson.readId(node, "an answer"),
                SpeechJson.unknown(node, Set.of("id", "when", "once", "effects")));
        final JsonNode once = node.get("once");
        if (once != null && !once.isBoolean()) {
            throw new IllegalArgumentException("\"once\" is true or false");
        }
        final Condition when = SpeechJson.value(Condition.CODEC, node, "when");
        return builder.when(when == null ? Condition.ALWAYS : when)
                .once(once != null && once.booleanValue())
                .effects(SpeechJson.list(Effect.CODEC, node, "effects")).build();
    }

    /**
     * Compares by everything the answer holds, the fields this version does not know included.
     *
     * @param other the other object
     * @return {@code true} if both are the same answer
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Answer that && this.id.equals(that.id) && this.when.equals(that.when)
                && this.once == that.once
                && this.effects.equals(that.effects) && this.unknown.equals(that.unknown);
    }

    /**
     * Returns the hash code of the answer.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.when, this.once, this.effects, this.unknown);
    }

    /**
     * Returns the answer for messages.
     *
     * @return its id, its condition, whether it is given only once, and its changes
     */
    @NotNull
    @Override
    public String toString() {
        return "Answer[" + this.id + ", when " + this.when + (this.once ? ", once, " : ", ") + this.effects + "]";
    }

    /**
     * Collects what an answer holds. Not thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The id.
         */
        @NotNull
        private final String id;

        /**
         * The fields this version does not know.
         */
        @NotNull
        private final Map<String, JsonNode> unknown;

        /**
         * When the answer is offered.
         */
        @NotNull
        private Condition when = Condition.ALWAYS;

        /**
         * Whether the answer is gone once it was given.
         */
        private boolean once;

        /**
         * What the answer changes.
         */
        @NotNull
        private List<Effect> effects = List.of();

        /**
         * Creates a builder.
         *
         * @param id      the id
         * @param unknown the fields this version does not know, which nobody changes from here on
         */
        private Builder(@NotNull final String id, @NotNull final Map<String, JsonNode> unknown) {
            this.id = id;
            this.unknown = unknown;
        }

        /**
         * Says when the answer is offered.
         *
         * @param condition the condition, {@link Condition#ALWAYS} to offer it always
         * @return this builder
         * @throws NullPointerException if {@code condition} is {@code null}
         */
        @NotNull
        public Builder when(@NotNull final Condition condition) {
            this.when = Objects.requireNonNull(condition, "condition");
            return this;
        }

        /**
         * Says whether the answer is no longer offered once the player has given it.
         *
         * @param onlyOnce {@code true} to offer it until it was given, {@code false} to offer it again
         * @return this builder
         */
        @NotNull
        public Builder once(final boolean onlyOnce) {
            this.once = onlyOnce;
            return this;
        }

        /**
         * Says what the answer changes, in place of what was said before.
         *
         * @param changes the changes, in the order they are applied
         * @return this builder
         * @throws NullPointerException if {@code changes} is or holds {@code null}
         */
        @NotNull
        public Builder effects(@NotNull final List<Effect> changes) {
            this.effects = List.copyOf(changes);
            return this;
        }

        /**
         * Builds the answer.
         *
         * @return the answer
         */
        @NotNull
        @Contract("-> new")
        public Answer build() {
            return new Answer(this);
        }
    }
}
