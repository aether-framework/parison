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
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.internal.StoredCodec;
import de.splatgames.parison.cutscene.api.internal.StoredObject;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.speech.PartId;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * One step of a scene: what happens, when it starts and what it lies in.
 *
 * <p>What happens is a {@link ContributedPayload} of some module, read with the
 * {@link de.splatgames.parison.cutscene.api.step.StepType} of its kind. A step whose module is missing keeps its data
 * as it is.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneStep {

    /**
     * The known fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("id", "in", "when", "start", "length", "holds", "note", "step");

    /**
     * The codec: {@code {"id": ..., "in": ..., "when": ..., "start": ..., "length": 800, "holds": false,
     * "note": ..., "step": {"$payload": ..., "version": 1, "data": ...}}}. It refuses only an id of the step
     * or of an answer in it that is no {@link PartId}.
     */
    @NotNull
    public static final Codec<SceneStep> CODEC = new StoredCodec<>("step", SceneStep::write, SceneStep::read);

    /**
     * What the step holds.
     */
    @NotNull
    private final Builder values;

    /**
     * Creates a step.
     *
     * @param values what it holds; not changed afterward
     */
    private SceneStep(@NotNull final Builder values) {
        this.values = values;
    }

    /**
     * Starts a step that plays in its turn and is waited for.
     *
     * @param id      the id, unique in the scene, in the form of a {@link PartId}; a new one comes from
     *                {@link de.splatgames.parison.module.api.StableIds}
     * @param payload what happens, as {@link de.splatgames.parison.cutscene.api.step.StepType#step(Object)} makes it
     * @return a builder
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the id has another form than a {@link PartId}, or the payload is a choice
     *                                  with an answer id of another form
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Builder builder(@NotNull final String id, @NotNull final ContributedPayload payload) {
        return new Builder(PartId.require(id, "a step"), StoredObject.empty(FIELDS)).payload(payload);
    }

    /**
     * Starts a changed copy, which keeps the id and everything that is not set anew.
     *
     * @return a builder that holds what this step holds
     */
    @NotNull
    @Contract("-> new")
    public Builder toBuilder() {
        return new Builder(this.values);
    }

    /**
     * Returns the id.
     *
     * @return the id, unique in the scene
     */
    @NotNull
    public String id() {
        return this.values.id;
    }

    /**
     * Returns what happens.
     *
     * @return the payload of the module that brought the kind; empty if the step was stored without a readable one
     */
    @NotNull
    public Optional<ContributedPayload> payload() {
        return Optional.ofNullable(this.values.payload);
    }

    /**
     * Returns what the step lies in.
     *
     * @return the step and outcome around it, or empty if it lies in the scene itself
     */
    @NotNull
    public Optional<Inside> inside() {
        return Optional.ofNullable(this.values.inside);
    }

    /**
     * Returns the condition under which the step plays.
     *
     * @return the condition; {@link Condition#ALWAYS} for none
     */
    @NotNull
    public Condition when() {
        return this.values.when;
    }

    /**
     * Returns when the step starts.
     *
     * @return the start; {@link StepStart#IN_TURN} unless somebody set another
     */
    @NotNull
    public StepStart start() {
        return this.values.start;
    }

    /**
     * Returns the length somebody set.
     *
     * @return milliseconds, or empty if the kind of step says how long it takes
     */
    @NotNull
    public OptionalInt length() {
        return this.values.length == null ? OptionalInt.empty() : OptionalInt.of(this.values.length);
    }

    /**
     * Tells whether the scene waits for the step before it goes on.
     *
     * @return {@code false} if what follows starts while this step still runs
     */
    public boolean holds() {
        return this.values.holds;
    }

    /**
     * Returns the note people left on the step.
     *
     * @return the note, or empty; it is not part of what plays
     */
    @NotNull
    public Optional<String> note() {
        return Optional.ofNullable(this.values.note);
    }

    /**
     * Returns the stored fields this version does not know.
     *
     * @return their names
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        return this.values.rest.unknownFields();
    }

    /**
     * Returns the known fields whose stored value this version cannot read. They count as absent and are kept.
     *
     * @return their names
     */
    @NotNull
    @Unmodifiable
    public Set<String> unreadFields() {
        return this.values.rest.unreadFields();
    }

    /**
     * Writes a step.
     *
     * @param step the step
     * @return the JSON
     */
    @NotNull
    private static ObjectNode write(@NotNull final SceneStep step) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("id", step.id());
        step.inside().ifPresent(inside -> node.set("in", StoredObject.encode(Inside.CODEC, inside)));
        if (!step.when().equals(Condition.ALWAYS)) {
            node.set("when", StoredObject.encode(Condition.CODEC, step.when()));
        }
        if (!step.start().equals(StepStart.IN_TURN)) {
            node.set("start", StoredObject.encode(StepStart.CODEC, step.start()));
        }
        step.length().ifPresent(millis -> node.put("length", millis));
        if (!step.holds()) {
            node.put("holds", false);
        }
        step.note().ifPresent(text -> node.put("note", text));
        step.payload().ifPresent(payload -> node.set("step",
                StoredObject.encode(ContributedPayload.CODEC, payload)));
        return step.values.rest.write(node);
    }

    /**
     * Reads a step.
     *
     * @param node the JSON
     * @return the step
     * @throws IllegalArgumentException if the id is missing or malformed, or the id of an answer is malformed
     */
    @NotNull
    private static SceneStep read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        final Builder values = new Builder(stored.id("a step"), stored);
        values.inside = stored.read("in", Inside.CODEC);
        values.when = Objects.requireNonNullElse(stored.read("when", Condition.CODEC), Condition.ALWAYS);
        values.start = Objects.requireNonNullElse(stored.take("start", StepStart.CODEC), StepStart.IN_TURN);
        values.length = stored.whole("length", 0).stream().boxed().findFirst().orElse(null);
        values.holds = stored.flag("holds", true);
        values.note = stored.text("note");
        values.payload = stored.take("step", ContributedPayload.CODEC);
        if (values.payload != null) {
            requireAnswerIds(values.payload);
        }
        return new SceneStep(values);
    }

    /**
     * Refuses a choice with an answer whose id has another form than a {@link PartId}. Data that cannot be read for
     * another reason is kept, but texts and other steps would name such an id.
     *
     * @param payload what the step does
     * @throws IllegalArgumentException if an answer has such an id
     */
    private static void requireAnswerIds(@NotNull final ContributedPayload payload) {
        if (payload.type().equals(CoreSteps.CHOICE.payload()) && payload.version().equals(CoreSteps.CHOICE.version())) {
            for (final JsonNode answer : payload.data().path("answers")) {
                if (answer.path("id").isString()) {
                    PartId.require(answer.path("id").stringValue(), "an answer");
                }
            }
        }
    }

    /**
     * Compares everything that is stored.
     *
     * @param other the other object
     * @return {@code true} if both say the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final SceneStep that && write(this).equals(write(that));
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.id(), this.length(), this.holds());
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

    /**
     * Builds a step.
     *
     * <p>A builder belongs to one thread.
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
         * What happens, or {@code null} if that could not be read.
         */
        @Nullable
        private ContributedPayload payload;

        /**
         * What the step lies in, or {@code null}.
         */
        @Nullable
        private Inside inside;

        /**
         * The condition.
         */
        @NotNull
        private Condition when = Condition.ALWAYS;

        /**
         * When it starts.
         */
        @NotNull
        private StepStart start = StepStart.IN_TURN;

        /**
         * The length in milliseconds, or {@code null}.
         */
        @Nullable
        private Integer length;

        /**
         * Whether the scene waits for it.
         */
        private boolean holds = true;

        /**
         * The note, or {@code null}.
         */
        @Nullable
        private String note;

        /**
         * What else was stored.
         */
        @NotNull
        private StoredObject rest;

        /**
         * Creates a builder.
         *
         * @param id   the id
         * @param rest what else was stored
         */
        private Builder(@NotNull final String id, @NotNull final StoredObject rest) {
            this.id = id;
            this.rest = rest;
        }

        /**
         * Creates a copy.
         *
         * @param other the other builder
         */
        private Builder(@NotNull final Builder other) {
            this(other.id, other.rest);
            this.payload = other.payload;
            this.inside = other.inside;
            this.when = other.when;
            this.start = other.start;
            this.length = other.length;
            this.holds = other.holds;
            this.note = other.note;
        }

        /**
         * Sets what happens.
         *
         * @param happens the payload
         * @return this builder
         * @throws NullPointerException     if {@code happens} is {@code null}
         * @throws IllegalArgumentException if it is a choice with an answer whose id has another form than a
         *                                  {@link PartId}, which the scene would refuse when it is read
         */
        @NotNull
        @Contract("_ -> this")
        public Builder payload(@NotNull final ContributedPayload happens) {
            requireAnswerIds(Objects.requireNonNull(happens, "happens"));
            this.payload = happens;
            this.rest = this.rest.without("step");
            return this;
        }

        /**
         * Puts the step into another one.
         *
         * @param around the step and outcome around it, or {@code null} for the scene itself
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder inside(@Nullable final Inside around) {
            this.inside = around;
            this.rest = this.rest.without("in");
            return this;
        }

        /**
         * Sets the condition under which the step plays.
         *
         * @param condition the condition; {@link Condition#ALWAYS} for none
         * @return this builder
         * @throws NullPointerException if {@code condition} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder when(@NotNull final Condition condition) {
            this.when = Objects.requireNonNull(condition, "condition");
            this.rest = this.rest.without("when");
            return this;
        }

        /**
         * Sets when the step starts.
         *
         * @param at the start
         * @return this builder
         * @throws NullPointerException if {@code at} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder start(@NotNull final StepStart at) {
            this.start = Objects.requireNonNull(at, "at");
            this.rest = this.rest.without("start");
            return this;
        }

        /**
         * Sets the length.
         *
         * @param millis milliseconds, 0 or more
         * @return this builder
         * @throws IllegalArgumentException if {@code millis} is negative
         */
        @NotNull
        @Contract("_ -> this")
        public Builder length(final int millis) {
            if (millis < 0) {
                throw new IllegalArgumentException("A length is 0 or more milliseconds, not " + millis);
            }
            this.length = millis;
            this.rest = this.rest.without("length");
            return this;
        }

        /**
         * Leaves the length to the kind of step.
         *
         * @return this builder
         */
        @NotNull
        @Contract("-> this")
        public Builder usualLength() {
            this.length = null;
            this.rest = this.rest.without("length");
            return this;
        }

        /**
         * Sets whether the scene waits for the step.
         *
         * @param waitedFor {@code false} if what follows starts while the step still runs
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder holds(final boolean waitedFor) {
            this.holds = waitedFor;
            this.rest = this.rest.without("holds");
            return this;
        }

        /**
         * Sets the note.
         *
         * @param text the note, or {@code null} for none
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder note(@Nullable final String text) {
            this.note = text;
            this.rest = this.rest.without("note");
            return this;
        }

        /**
         * Returns the step.
         *
         * @return the step
         */
        @NotNull
        @Contract("-> new")
        public SceneStep build() {
            return new SceneStep(new Builder(this));
        }
    }
}
