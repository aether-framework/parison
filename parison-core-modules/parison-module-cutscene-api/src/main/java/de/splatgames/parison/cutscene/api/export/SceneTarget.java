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

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.scene.SceneSettings;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What an engine can play of a scene.
 *
 * <p>A target names kinds of steps and features. Parison refuses every scene that needs something it does not name,
 * also what later versions add, so an engine never gets half a scene. What the game can do without, the target leaves
 * out with a reason ({@link Builder#leavesOut(SceneFeature, LocalizedText) leavesOut}); people then see a warning
 * where the scene has it. {@link SceneFormat} shows a whole target.
 *
 * <p>The target knows what Parison's own kinds of steps hold. Of a kind another module brings it knows only whether
 * the engine plays it; what such a step names, the export itself has to be ready for.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneTarget {

    /**
     * The name of the format that writes every scene.
     */
    @NotNull
    private static final String PLAIN_FORMAT = "parison-scene";

    /**
     * The name of the format.
     */
    @NotNull
    private final String format;

    /**
     * The name of the engine.
     */
    @NotNull
    private final LocalizedText title;

    /**
     * The kinds of steps it plays.
     */
    @NotNull
    @Unmodifiable
    private final List<StepType<?>> plays;

    /**
     * The features it supports.
     */
    @NotNull
    @Unmodifiable
    private final Set<SceneFeature> features;

    /**
     * The features it leaves out, and why.
     */
    @NotNull
    @Unmodifiable
    private final Map<SceneFeature, LocalizedText> leftOut;

    /**
     * The kinds of changes of the world it knows.
     */
    @NotNull
    @Unmodifiable
    private final List<Effect.Kind<?>> effects;

    /**
     * The most answers of a choice, or {@code null}.
     */
    @Nullable
    private final Integer maxAnswers;

    /**
     * Whether it knows only cells.
     */
    private final boolean needsCells;

    /**
     * The size of the engine's picture, or {@code null} where it is not known.
     */
    @Nullable
    private final SceneSettings.Picture picture;

    /**
     * Creates a target.
     *
     * @param builder what it names
     */
    private SceneTarget(@NotNull final Builder builder) {
        this.format = builder.format;
        this.title = builder.title;
        this.plays = List.copyOf(builder.plays);
        this.features = Collections.unmodifiableSet(EnumSet.copyOf(builder.features));
        this.leftOut = Collections.unmodifiableMap(new EnumMap<>(builder.leftOut));
        this.effects = List.copyOf(builder.effects);
        this.maxAnswers = builder.maxAnswers;
        this.needsCells = builder.needsCells;
        this.picture = builder.picture;
    }

    /**
     * Starts a target that plays nothing yet.
     *
     * @param format the name of the format, lower-case letters, digits and hyphens, such as {@code "acme"}
     * @param title  the name of the engine, as people see it
     * @return a builder
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the name is blank
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Builder of(@NotNull final String format, @NotNull final LocalizedText title) {
        return new Builder(format, title);
    }

    /**
     * Returns the name of the format.
     *
     * @return the name
     */
    @NotNull
    public String format() {
        return this.format;
    }

    /**
     * Returns the name of the engine.
     *
     * @return the title
     */
    @NotNull
    public LocalizedText title() {
        return this.title;
    }

    /**
     * Returns the kinds of steps the engine plays.
     *
     * @return the kinds
     */
    @NotNull
    @Unmodifiable
    public List<StepType<?>> plays() {
        return this.plays;
    }

    /**
     * Returns the features the engine supports.
     *
     * @return the features
     */
    @NotNull
    @Unmodifiable
    public Set<SceneFeature> features() {
        return this.features;
    }

    /**
     * Returns the features the export leaves out.
     *
     * @return the features and why each may be missing
     */
    @NotNull
    @Unmodifiable
    public Map<SceneFeature, LocalizedText> leftOut() {
        return this.leftOut;
    }

    /**
     * Returns the changes of the world the engine knows.
     *
     * @return the kinds of change
     */
    @NotNull
    @Unmodifiable
    public List<Effect.Kind<?>> effects() {
        return this.effects;
    }

    /**
     * Returns the most answers a choice may have.
     *
     * @return the number, or empty for any
     */
    @NotNull
    public OptionalInt maxAnswers() {
        return this.maxAnswers == null ? OptionalInt.empty() : OptionalInt.of(this.maxAnswers);
    }

    /**
     * Tells whether the engine knows only cells.
     *
     * @return {@code true} if a spot between cells cannot be exported
     */
    public boolean needsCells() {
        return this.needsCells;
    }

    /**
     * Returns how much of a map the engine shows at once.
     *
     * <p>Parison offers the size in the project's settings, and the editor frames scenes with it until a person picks
     * another one: what a person chose always wins.
     *
     * @return the size in the game's pixels, or empty if the engine does not say
     */
    @NotNull
    public Optional<SceneSettings.Picture> picture() {
        return Optional.ofNullable(this.picture);
    }

    /**
     * Returns what of a scene the engine does not play.
     *
     * @param scene the scene
     * @return first what makes the export refuse the scene, then what it leaves out; empty if it plays everything
     * @throws NullPointerException if {@code scene} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<SceneFinding> findings(@NotNull final ExportedScene scene) {
        return SceneNeeds.of(Objects.requireNonNull(scene, "scene"), this);
    }

    /**
     * Refuses a scene that needs something the engine does not play.
     *
     * @param scene the scene
     * @return the refusal, which names what and in which steps, counted from 1 as the scene lists them; empty if the
     *         export may write the scene
     * @throws NullPointerException if {@code scene} is {@code null}
     */
    @NotNull
    public Optional<FormatRefusal> refusal(@NotNull final ExportedScene scene) {
        final List<SceneFinding> refused = this.findings(scene).stream().filter(SceneFinding::refuses).toList();
        if (refused.isEmpty()) {
            return Optional.empty();
        }
        final List<String> order = scene.allSteps().stream().map(ExportedStep::id).toList();
        return Optional.of(FormatRefusal.of(RefusalText.of(this.title, refused, order)).instead(PLAIN_FORMAT));
    }

    /**
     * Returns the format's name, for messages and logs.
     *
     * @return a short text
     */
    @NotNull
    @Override
    public String toString() {
        return "SceneTarget[" + this.format + "]";
    }

    /**
     * Builds a target.
     *
     * <p>A builder belongs to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The name of the format.
         */
        @NotNull
        private final String format;

        /**
         * The name of the engine.
         */
        @NotNull
        private final LocalizedText title;

        /**
         * The kinds of steps it plays.
         */
        @NotNull
        private final List<StepType<?>> plays = new ArrayList<>();

        /**
         * The features it supports.
         */
        @NotNull
        private final Set<SceneFeature> features = EnumSet.noneOf(SceneFeature.class);

        /**
         * The features it leaves out, and why.
         */
        @NotNull
        private final Map<SceneFeature, LocalizedText> leftOut = new EnumMap<>(SceneFeature.class);

        /**
         * The kinds of changes of the world it knows.
         */
        @NotNull
        private final List<Effect.Kind<?>> effects = new ArrayList<>();

        /**
         * The most answers of a choice, or {@code null}.
         */
        @Nullable
        private Integer maxAnswers;

        /**
         * Whether it knows only cells.
         */
        private boolean needsCells;

        /**
         * The size of the picture, or {@code null}.
         */
        @Nullable
        private SceneSettings.Picture picture;

        /**
         * Creates a builder.
         *
         * @param format the name of the format
         * @param title  the name of the engine
         * @throws IllegalArgumentException if the name is blank
         */
        private Builder(@NotNull final String format, @NotNull final LocalizedText title) {
            this.format = Objects.requireNonNull(format, "format");
            this.title = Objects.requireNonNull(title, "title");
            if (format.isBlank()) {
                throw new IllegalArgumentException("The name of a format is not blank");
            }
        }

        /**
         * Names kinds of steps the engine plays: those of {@link CoreSteps} and of any module.
         *
         * @param kinds the kinds
         * @return this builder
         * @throws NullPointerException if a kind is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder plays(@NotNull final StepType<?>... kinds) {
            this.plays.addAll(List.of(kinds));
            return this;
        }

        /**
         * Names features the engine supports.
         *
         * @param supported the features
         * @return this builder
         * @throws NullPointerException if a feature is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder supports(@NotNull final SceneFeature... supported) {
            this.features.addAll(List.of(supported));
            return this;
        }

        /**
         * Names a feature the engine does not have and the game can do without. People see a warning where a scene
         * has it, and the export writes the scene without it.
         *
         * @param feature the feature
         * @param why     why the game is fine without, as a hint to the people who make it
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder leavesOut(@NotNull final SceneFeature feature, @NotNull final LocalizedText why) {
            this.leftOut.put(Objects.requireNonNull(feature, "feature"), Objects.requireNonNull(why, "why"));
            return this;
        }

        /**
         * Names the changes of the world the engine knows, which {@link CoreSteps#CHANGE} and the answers of a choice
         * or other outcomes make. What a step of a module changes by itself is not compared: the format that plays the
         * step writes it as what it is.
         *
         * @param kinds the kinds of change, such as {@link Effect#FLAG}
         * @return this builder
         * @throws NullPointerException if a kind is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder effects(@NotNull final Effect.Kind<?>... kinds) {
            this.effects.addAll(List.of(kinds));
            return this;
        }

        /**
         * Sets the most answers a choice may have. Without it the engine takes any number.
         *
         * @param most the number, 1 or more
         * @return this builder
         * @throws IllegalArgumentException if the number is less than 1
         */
        @NotNull
        @Contract("_ -> this")
        public Builder maxAnswers(final int most) {
            if (most < 1) {
                throw new IllegalArgumentException("A choice has 1 answer or more, not at most " + most);
            }
            this.maxAnswers = most;
            return this;
        }

        /**
         * Says that the engine places people on cells only. Every {@link ExportedSpot} of a walk, a start and a
         * trigger then has a cell.
         *
         * @return this builder
         */
        @NotNull
        @Contract("-> this")
        public Builder needsCells() {
            this.needsCells = true;
            return this;
        }

        /**
         * Says how much of a map the engine shows at once, in the game's pixels before the picture is scaled to a
         * screen. Without it the size is not known, and people pick it themselves.
         *
         * @param width  the width, 1 or more
         * @param height the height, 1 or more
         * @return this builder
         * @throws IllegalArgumentException if a side is less than 1
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder picture(final int width, final int height) {
            this.picture = new SceneSettings.Picture(width, height);
            return this;
        }

        /**
         * Returns the target.
         *
         * @return the target
         * @throws IllegalArgumentException if a feature is both supported and left out; the message names it
         */
        @NotNull
        @Contract("-> new")
        public SceneTarget build() {
            for (final SceneFeature feature : this.leftOut.keySet()) {
                if (this.features.contains(feature)) {
                    throw new IllegalArgumentException("The target \"" + this.format + "\" both supports and leaves"
                            + " out SceneFeature." + feature + "; keep one");
                }
            }
            return new SceneTarget(this);
        }
    }
}
