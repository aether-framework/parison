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

package de.splatgames.parison.cutscene.api.export;

import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One way a step can go, such as an answer, with the steps inside it. The game takes exactly one of a step's outcomes.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportedOutcome {

    /**
     * The outcome as the kind of step names it.
     */
    @NotNull
    private final Outcome outcome;

    /**
     * The text, or {@code null}.
     */
    @Nullable
    private final ExportedText text;

    /**
     * The steps inside.
     */
    @NotNull
    @Unmodifiable
    private final List<ExportedStep> steps;

    /**
     * Creates an outcome.
     *
     * @param outcome the outcome as the kind of step names it
     * @param text    the text, or {@code null}
     * @param steps   the steps inside
     */
    ExportedOutcome(@NotNull final Outcome outcome, @Nullable final ExportedText text,
                    @NotNull final List<ExportedStep> steps) {
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.text = text;
        this.steps = List.copyOf(steps);
    }

    /**
     * Returns the id.
     *
     * @return the id, unique in the step
     */
    @NotNull
    public String id() {
        return this.outcome.id();
    }

    /**
     * Returns when it can be taken.
     *
     * @return the condition; {@link Condition#ALWAYS} for none
     */
    @NotNull
    public Condition when() {
        return this.outcome.when();
    }

    /**
     * Returns the words it is offered with.
     *
     * @return the text, which every answer of a choice has; empty if the player does not see the outcome
     */
    @NotNull
    public Optional<ExportedText> text() {
        return Optional.ofNullable(this.text);
    }

    /**
     * Returns what changes when it is taken, before the first step inside.
     *
     * @return the changes, in order
     */
    @NotNull
    @Unmodifiable
    public List<SceneChange> changes() {
        return this.outcome.changes();
    }

    /**
     * Returns the steps inside. After the last one the scene goes on behind the step this outcome belongs to.
     *
     * @return the steps, in order
     */
    @NotNull
    @Unmodifiable
    public List<ExportedStep> steps() {
        return this.steps;
    }
}
