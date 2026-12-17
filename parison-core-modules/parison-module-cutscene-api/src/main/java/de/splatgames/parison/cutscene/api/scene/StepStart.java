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
 * When a step starts: usually once everything before it has ended, otherwise together with an earlier step or when
 * that one ends; in each case after an optional delay.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StepStart {

    /**
     * When everything before the step has ended that the scene waits for.
     */
    @NotNull
    public static final StepStart IN_TURN = new StepStart(null, null, 0, StoredObject.empty(Set.of()));

    /**
     * The known fields.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> FIELDS = Set.of("with", "after", "delay");

    /**
     * The codec: {@code {"with": "<step id>", "delay": 600}} or {@code {"after": "<step id>"}}, or a delay alone.
     */
    @NotNull
    public static final Codec<StepStart> CODEC = new StoredCodec<>("start", StepStart::write, StepStart::read);

    /**
     * The id of the step this one starts with, or {@code null}.
     */
    @Nullable
    private final String with;

    /**
     * The id of the step whose end this one waits for, or {@code null}.
     */
    @Nullable
    private final String after;

    /**
     * The delay in milliseconds.
     */
    private final int delay;

    /**
     * What else was stored.
     */
    @NotNull
    private final StoredObject rest;

    /**
     * Creates a start.
     *
     * @param with  the step it starts with, or {@code null}
     * @param after the step whose end it waits for, or {@code null}
     * @param delay the delay in milliseconds
     * @param rest  what else was stored
     */
    private StepStart(@Nullable final String with, @Nullable final String after, final int delay,
                      @NotNull final StoredObject rest) {
        this.with = with;
        this.after = after;
        this.delay = delay;
        this.rest = rest;
    }

    /**
     * Returns the start together with an earlier step.
     *
     * @param step the id of the step
     * @return the start, without a delay
     * @throws NullPointerException if {@code step} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static StepStart with(@NotNull final String step) {
        return new StepStart(Objects.requireNonNull(step, "step"), null, 0, StoredObject.empty(FIELDS));
    }

    /**
     * Returns the start at the end of an earlier step.
     *
     * @param step the id of the step
     * @return the start, without a delay
     * @throws NullPointerException if {@code step} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static StepStart after(@NotNull final String step) {
        return new StepStart(null, Objects.requireNonNull(step, "step"), 0, StoredObject.empty(FIELDS));
    }

    /**
     * Returns this start with another delay.
     *
     * @param millis the delay in milliseconds
     * @return the copy
     * @throws IllegalArgumentException if {@code millis} is negative
     */
    @NotNull
    @Contract("_ -> new")
    public StepStart withDelay(final int millis) {
        if (millis < 0) {
            throw new IllegalArgumentException("A delay is 0 or more milliseconds, not " + millis);
        }
        return new StepStart(this.with, this.after, millis, this.rest.without("delay"));
    }

    /**
     * Returns the step this one starts with.
     *
     * @return its id, or empty
     */
    @NotNull
    public Optional<String> with() {
        return Optional.ofNullable(this.with);
    }

    /**
     * Returns the step whose end this one waits for.
     *
     * @return its id, or empty
     */
    @NotNull
    public Optional<String> after() {
        return Optional.ofNullable(this.after);
    }

    /**
     * Returns the delay.
     *
     * @return milliseconds, 0 or more
     */
    public int delay() {
        return this.delay;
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
     * Writes a start.
     *
     * @param start the start
     * @return the JSON
     */
    @NotNull
    private static ObjectNode write(@NotNull final StepStart start) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        start.with().ifPresent(step -> node.put("with", step));
        start.after().ifPresent(step -> node.put("after", step));
        if (start.delay != 0) {
            node.put("delay", start.delay);
        }
        return start.rest.write(node);
    }

    /**
     * Reads a start.
     *
     * @param node the JSON
     * @return the start
     * @throws IllegalArgumentException if it is malformed or names two steps
     */
    @NotNull
    private static StepStart read(@NotNull final JsonNode node) {
        final StoredObject stored = StoredObject.of(node, FIELDS);
        final StepStart start = new StepStart(stored.text("with"), stored.text("after"),
                stored.whole("delay", 0).orElse(0), stored);
        stored.requireReadable();
        if (start.with != null && start.after != null) {
            throw new IllegalArgumentException("a step starts with or after another, not both");
        }
        return start;
    }

    /**
     * Compares the steps, the delay and the fields this version does not know.
     *
     * @param other the other object
     * @return {@code true} if both say the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final StepStart that && write(this).equals(write(that));
    }

    /**
     * Returns a hash code matching {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.with, this.after, this.delay);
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
