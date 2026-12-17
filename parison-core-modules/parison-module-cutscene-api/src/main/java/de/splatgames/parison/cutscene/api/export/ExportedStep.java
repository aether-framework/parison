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

import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.CutsceneFields;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * One step of an exported scene, with the names the engine knows.
 *
 * <p>An export asks a step for each kind it plays, and looks up what the data names:
 *
 * {@snippet lang=java :
 * step.read(CoreSteps.LINE).ifPresent(line -> command("say", step.text().key()));
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportedStep {

    /**
     * The step as stored.
     */
    @NotNull
    private final SceneStep stored;

    /**
     * The title of its kind.
     */
    @NotNull
    private final LocalizedText title;

    /**
     * What it changes by itself.
     */
    @NotNull
    @Unmodifiable
    private final List<SceneChange> changes;

    /**
     * The ways it can go.
     */
    @NotNull
    @Unmodifiable
    private final List<ExportedOutcome> outcomes;

    /**
     * Finds what the ids are called.
     */
    @NotNull
    private final SceneNames names;

    /**
     * The fields somebody still has to fill in.
     */
    @NotNull
    @Unmodifiable
    private final List<Field> missing;

    /**
     * The cast members its form names.
     */
    @NotNull
    @Unmodifiable
    private final List<String> people;

    /**
     * The spots its form names.
     */
    @NotNull
    @Unmodifiable
    private final List<Spot> spots;

    /**
     * Creates a step.
     *
     * @param builder what it holds
     */
    private ExportedStep(@NotNull final Builder builder) {
        this.stored = builder.stored;
        this.title = builder.title;
        this.changes = builder.changes;
        this.outcomes = List.copyOf(builder.outcomes);
        this.names = builder.names;
        this.missing = builder.missing;
        this.people = List.copyOf(builder.people);
        this.spots = List.copyOf(builder.spots);
    }

    /**
     * Starts a step of a known kind that changes nothing and holds no others. Parison does this; an export only reads
     * steps.
     *
     * @param stored the step as stored
     * @param kind   its kind; from its form come the title, what is not filled in yet, and the cast members and spots
     *               the step names
     * @param names  finds what the ids are called
     * @return a builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Builder builder(@NotNull final SceneStep stored, @NotNull final StepKind kind,
                                  @NotNull final SceneNames names) {
        return new Builder(stored, kind.title(), names).of(kind);
    }

    /**
     * Starts a step whose kind is not installed. It changes nothing and holds no others.
     *
     * @param stored the step as stored
     * @param title  the title of its kind, for messages
     * @param names  finds what the ids are called
     * @return a builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Builder builder(@NotNull final SceneStep stored, @NotNull final LocalizedText title,
                                  @NotNull final SceneNames names) {
        return new Builder(stored, title, names);
    }

    /**
     * Returns the id.
     *
     * @return the id, unique in the scene and the same in every export
     */
    @NotNull
    public String id() {
        return this.stored.id();
    }

    /**
     * Returns the title of the step's kind.
     *
     * @return the title, such as "Give an item"
     */
    @NotNull
    public LocalizedText title() {
        return this.title;
    }

    /**
     * Returns the step as stored, with its condition, its start, its length and whether the scene waits for it.
     *
     * @return the step
     */
    @NotNull
    public SceneStep stored() {
        return this.stored;
    }

    /**
     * Reads the step as one of a kind.
     *
     * @param <D>  what the step's data is read as
     * @param type the kind, such as {@link de.splatgames.parison.cutscene.api.core.CoreSteps#WALK}
     * @return the data, or empty if the step is of another kind
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public <D> Optional<D> read(@NotNull final StepType<D> type) {
        Objects.requireNonNull(type, "type");
        return this.stored.payload().flatMap(type::read);
    }

    /**
     * Returns where a spot lies.
     *
     * @param spot a spot the step's data names
     * @return the place on the map; empty if the spot is near somebody ({@link Spot#NEAR}), whose place only the game
     *         knows
     * @throws NullPointerException if {@code spot} is {@code null}
     */
    @NotNull
    public Optional<ExportedSpot> spot(@NotNull final Spot spot) {
        return this.names.spot(Objects.requireNonNull(spot, "spot"));
    }

    /**
     * Returns somebody of the cast.
     *
     * @param id the id the step's data names
     * @return the cast member
     * @throws NullPointerException   if {@code id} is {@code null}
     * @throws NoSuchElementException if nobody in the cast has the id; Parison exports no such scene
     */
    @NotNull
    public ExportedCastMember who(@NotNull final String id) {
        return this.names.member(Objects.requireNonNull(id, "id")).orElseThrow(() -> new NoSuchElementException(
                "Nobody in the cast has the id \"" + id + "\", which the step " + this.id() + " names"));
    }

    /**
     * Returns the words of a line, the text {@code text}.
     *
     * @return the text; its key is there even if nobody wrote the words yet
     */
    @NotNull
    public ExportedText text() {
        return this.text("text");
    }

    /**
     * Returns a text of the step.
     *
     * @param slot the name the kind of step gives the text
     * @return the text; its key is there even if nobody wrote the words yet
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    @NotNull
    public ExportedText text(@NotNull final String slot) {
        return this.names.text(this.id(), Objects.requireNonNull(slot, "slot"));
    }

    /**
     * Returns what a flag is called in the export.
     *
     * @param flag a flag the step names
     * @return the key
     * @throws NullPointerException if {@code flag} is {@code null}
     */
    @NotNull
    public String keyOf(@NotNull final FlagRef flag) {
        return this.names.key(Objects.requireNonNull(flag, "flag"));
    }

    /**
     * Returns what a variable is called in the export.
     *
     * @param variable a variable the step names
     * @return the key
     * @throws NullPointerException if {@code variable} is {@code null}
     */
    @NotNull
    public String keyOf(@NotNull final VariableRef variable) {
        return this.names.key(Objects.requireNonNull(variable, "variable"));
    }

    /**
     * Returns the fields somebody still has to fill in. An export never sees any: Parison refuses the scene.
     *
     * @return the fields that are empty and must not be
     */
    @NotNull
    @Unmodifiable
    List<Field> missing() {
        return this.missing;
    }

    /**
     * Returns the cast members the form of the step names.
     *
     * @return the ids
     */
    @NotNull
    @Unmodifiable
    List<String> people() {
        return this.people;
    }

    /**
     * Returns the spots the form of the step names.
     *
     * @return the spots
     */
    @NotNull
    @Unmodifiable
    List<Spot> spots() {
        return this.spots;
    }

    /**
     * Returns what the step changes by itself, without what its outcomes change.
     *
     * @return the changes, in order
     */
    @NotNull
    @Unmodifiable
    public List<SceneChange> changes() {
        return this.changes;
    }

    /**
     * Returns the ways the step can go, each with the steps inside.
     *
     * @return the answers of a choice and the like, in order; empty for a step that holds no others
     */
    @NotNull
    @Unmodifiable
    public List<ExportedOutcome> outcomes() {
        return this.outcomes;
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
         * The step as stored.
         */
        @NotNull
        private final SceneStep stored;

        /**
         * The title of its kind.
         */
        @NotNull
        private final LocalizedText title;

        /**
         * Finds what the ids are called.
         */
        @NotNull
        private final SceneNames names;

        /**
         * What it changes by itself.
         */
        @NotNull
        @Unmodifiable
        private List<SceneChange> changes = List.of();

        /**
         * The ways it can go.
         */
        @NotNull
        private final List<ExportedOutcome> outcomes = new ArrayList<>();

        /**
         * The fields somebody still has to fill in.
         */
        @NotNull
        @Unmodifiable
        private List<Field> missing = List.of();

        /**
         * The cast members its form names.
         */
        @NotNull
        private final List<String> people = new ArrayList<>();

        /**
         * The spots its form names.
         */
        @NotNull
        private final List<Spot> spots = new ArrayList<>();

        /**
         * Creates a builder.
         *
         * @param stored the step as stored
         * @param title  the title of its kind
         * @param names  finds what the ids are called
         */
        private Builder(@NotNull final SceneStep stored, @NotNull final LocalizedText title,
                        @NotNull final SceneNames names) {
            this.stored = Objects.requireNonNull(stored, "stored");
            this.title = Objects.requireNonNull(title, "title");
            this.names = Objects.requireNonNull(names, "names");
        }

        /**
         * Takes over what the form of a kind says about the step.
         *
         * @param kind the kind
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        private Builder of(@NotNull final StepKind kind) {
            this.stored.payload().ifPresent(payload -> {
                this.missing = kind.missing(payload);
                for (final Field field : kind.fields().fields()) {
                    final JsonNode value = payload.data().path(field.id());
                    if (field.type().equals(CutsceneFields.CAST_MEMBER) && value.isString()
                            && !value.stringValue().isBlank()) {
                        this.people.add(value.stringValue());
                    } else if (field.type().equals(CutsceneFields.SPOT) && value.isObject()) {
                        Spot.CODEC.parse(JsonNodeOps.INSTANCE, value).result().ifPresent(this.spots::add);
                    }
                }
            });
            return this;
        }

        /**
         * Sets what the step changes by itself.
         *
         * @param happens the changes, in order
         * @return this builder
         * @throws NullPointerException if the list or a change is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder changes(@NotNull final List<SceneChange> happens) {
            this.changes = List.copyOf(happens);
            return this;
        }

        /**
         * Adds a way the step can go.
         *
         * @param outcome the outcome
         * @param inside  the steps inside, in order
         * @return this builder
         * @throws NullPointerException if an argument or a step is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder outcome(@NotNull final Outcome outcome, @NotNull final List<ExportedStep> inside) {
            this.outcomes.add(new ExportedOutcome(outcome,
                    outcome.text().map(slot -> this.names.text(this.stored.id(), slot)).orElse(null), inside));
            return this;
        }

        /**
         * Returns the step.
         *
         * @return the step
         */
        @NotNull
        @Contract("-> new")
        public ExportedStep build() {
            return new ExportedStep(this);
        }
    }
}
