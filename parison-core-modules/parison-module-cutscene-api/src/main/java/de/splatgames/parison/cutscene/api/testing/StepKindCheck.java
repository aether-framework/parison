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

package de.splatgames.parison.cutscene.api.testing;

import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.StepContext;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldViolation;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Finds what is wrong with a kind of step by asking it about examples.
 *
 * <p>Belongs to one check and one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StepKindCheck {

    /**
     * What the kind may ask.
     */
    @NotNull
    private static final StepContext CONTEXT = new SampleContext(SampleScene.of().scene());

    /**
     * The kind.
     */
    @NotNull
    private final StepKind kind;

    /**
     * Steps of the kind.
     */
    @NotNull
    @Unmodifiable
    private final List<ContributedPayload> examples;

    /**
     * What is wrong, each once.
     */
    @NotNull
    private final Set<String> problems = new LinkedHashSet<>();

    /**
     * Creates a check.
     *
     * @param kind     the kind
     * @param examples steps of the kind
     */
    StepKindCheck(@NotNull final StepKind kind, @NotNull final List<ContributedPayload> examples) {
        this.kind = kind;
        this.examples = examples;
    }

    /**
     * Asks the kind about every example.
     *
     * @return what is wrong and what to do about it, or an empty list
     */
    @NotNull
    @Unmodifiable
    List<String> problems() {
        if (this.examples.isEmpty()) {
            this.problems.add("There is no example. Pass a step to check(...): TYPE.step(...).");
        }
        for (int number = 1; number <= this.examples.size(); number++) {
            this.example("example " + number, this.examples.get(number - 1));
        }
        return List.copyOf(this.problems);
    }

    /**
     * Asks the kind about one example.
     *
     * @param name what messages call it
     * @param step the example
     */
    private void example(@NotNull final String name, @NotNull final ContributedPayload step) {
        if (!step.type().equals(this.kind.type())) {
            this.problems.add("The " + name + " is a step \"" + step.type()
                    + "\". Make it with the TYPE of this kind.");
            return;
        }
        final List<Field> missing = this.kind.missing(step);
        if (!missing.isEmpty()) {
            missing.forEach(field -> this.problems.add("The " + name + " leaves the field \"" + field.id()
                    + "\" empty. Fill it in: an unfinished step cannot be checked."));
            return;
        }
        final Optional<ContributedPayload> again = stored(this.kind.stepType(), step);
        if (again.isEmpty()) {
            this.problems.add("The " + name + " cannot be read back. The codec and the constructor of the data have to"
                    + " accept what TYPE.step(...) writes.");
            return;
        }
        if (!again.get().equals(step)) {
            this.problems.add("The " + name + " is not the same after it was read and written. The codec loses or"
                    + " changes a value.");
        }
        this.form(name, step);
        this.texts(name, step);
        this.asked(name, "changes", () -> this.kind.changes(step, CONTEXT));
    }

    /**
     * Reads a step and writes it again.
     *
     * @param <D>  what the step's data is read as
     * @param type how the step is stored
     * @param step the step
     * @return the step written again, or empty if it cannot be read
     */
    @NotNull
    private static <D> Optional<ContributedPayload> stored(@NotNull final StepType<D> type,
                                                           @NotNull final ContributedPayload step) {
        return type.read(step).map(type::step);
    }

    /**
     * Compares an example with the form and looks at its length.
     *
     * @param name what messages call it
     * @param step the example
     */
    private void form(@NotNull final String name, @NotNull final ContributedPayload step) {
        if (!step.data().isObject()) {
            return;
        }
        for (final FieldViolation violation : this.kind.fields().check(step.data())) {
            if (!violation.code().equals(FieldViolation.UNKNOWN_FIELD)) {
                this.problems.add("People cannot enter the " + name + ": the form says \"" + violation.message()
                        + "\" about \"" + violation.path() + "\". Change the example or the field.");
            }
        }
        final StepLength length = this.kind.length();
        if (length.kind() == StepLength.Kind.FIELD) {
            final String field = length.fields().getFirst();
            if (step.data().path(field).asLong(0) < 0) {
                this.problems.add("The length comes from \"" + field + "\", which is below 0 in the " + name
                        + ". Add withBounds(0, ...) to the field.");
            }
        }
    }

    /**
     * Looks at the texts of an example and at the outcomes and the length that name them.
     *
     * @param name what messages call it
     * @param step the example
     */
    private void texts(@NotNull final String name, @NotNull final ContributedPayload step) {
        final Set<String> slots = new HashSet<>();
        final Optional<List<TextSlot>> texts = this.asked(name, "texts", () -> this.kind.texts(step));
        for (final TextSlot slot : texts.orElseGet(List::of)) {
            if (!slots.add(slot.name())) {
                this.problems.add("texts(...) names two texts \"" + slot.name() + "\" for the " + name
                        + ". Give each its own name.");
            }
        }
        final Set<String> ids = new HashSet<>();
        final Optional<List<Outcome>> outcomes = this.asked(name, "outcomes",
                () -> this.kind.outcomes(step, CONTEXT));
        if (this.kind.isContainer() && outcomes.filter(List::isEmpty).isPresent()) {
            this.problems.add("outcomes(...) names none for the " + name + ", so no step can lie inside.");
        }
        for (final Outcome outcome : outcomes.orElseGet(List::of)) {
            if (!ids.add(outcome.id())) {
                this.problems.add("outcomes(...) names two outcomes \"" + outcome.id() + "\" for the " + name
                        + ". Give each its own id.");
            }
            if (texts.isPresent()) {
                outcome.text().filter(slot -> !slots.contains(slot)).ifPresent(slot -> this.problems.add(
                        "The outcome \"" + outcome.id() + "\" has the text \"" + slot + "\", which texts(...) does"
                                + " not name. Add it there, or nobody can write it."));
            }
        }
        if (texts.isPresent()) {
            this.kind.length().slot().filter(slot -> !slots.contains(slot)).ifPresent(slot -> this.problems.add(
                    "The length waits for the text \"" + slot + "\", which texts(...) does not name. Add it there."));
        }
    }

    /**
     * Asks a function of the author and notes if it fails.
     *
     * @param <R>      what it returns
     * @param name     what messages call the example
     * @param function the name of the function
     * @param question asks it
     * @return the answer, or empty if it failed
     */
    @NotNull
    private <R> Optional<R> asked(@NotNull final String name, @NotNull final String function,
                                  @NotNull final Supplier<R> question) {
        try {
            return Optional.of(question.get());
        } catch (final RuntimeException failed) {
            this.problems.add(function + "(...) fails for the " + name + ": " + failed);
            return Optional.empty();
        }
    }
}
