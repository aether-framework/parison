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

package de.splatgames.parison.world.service;

import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.world.WorldModule;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.GameDate;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionIssue;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.extension.CalendarPreset;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.SituationInput;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import de.splatgames.parison.world.condition.ConditionEvaluator;
import de.splatgames.parison.world.term.BuiltInTerms;
import de.splatgames.parison.world.term.Texts;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The {@link World} of one project: its settings, the world's own terms and the terms, inputs and presets of the
 * active modules.
 *
 * <p>Instances are immutable and thread-safe if the contributions are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldService implements World {

    /**
     * The world's own calendar preset: a plain day from 00:00 to 24:00, seven weekdays, no seasons.
     */
    @NotNull
    public static final CalendarPreset PLAIN = new CalendarPreset("plain",
            Texts.of("Plain days", "Einfache Tage", "シンプルな日"), Calendar.PLAIN);

    /**
     * The settings.
     */
    @NotNull
    private final WorldSettings settings;

    /**
     * The terms by id, the world's own first.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, ConditionTerm> terms;

    /**
     * The situation inputs by id.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, SituationInput> inputs;

    /**
     * The calendar presets, the plain one first.
     */
    @NotNull
    @Unmodifiable
    private final List<CalendarPreset> presets;

    /**
     * The evaluator over the terms and settings.
     */
    @NotNull
    private final ConditionEvaluator evaluator;

    /**
     * Creates a world.
     *
     * @param settings the settings
     * @param terms    the terms by id, the world's own included
     * @param inputs   the situation inputs by id
     * @param presets  the calendar presets, the plain one included
     * @param services the services the terms read project data through
     */
    private WorldService(@NotNull final WorldSettings settings, @NotNull final Map<String, ConditionTerm> terms,
                         @NotNull final Map<String, SituationInput> inputs,
                         @NotNull final List<CalendarPreset> presets, @NotNull final Services services) {
        this.settings = settings;
        this.terms = Collections.unmodifiableMap(new LinkedHashMap<>(terms));
        this.inputs = Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
        this.presets = List.copyOf(presets);
        this.evaluator = new ConditionEvaluator(this.terms, settings, services);
    }

    /**
     * Opens the world of the project a service call works in.
     *
     * @param call the service call
     * @return the world
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @NotNull
    public static WorldService open(@NotNull final ServiceCall call) {
        Objects.requireNonNull(call, "call");
        return of(settingsOf(call.documents()), call.extensions(), call.services());
    }

    /**
     * Returns the world of settings with the contributions of the active modules.
     *
     * @param settings   the settings
     * @param extensions the contributions to the world's extension points
     * @return the world
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static WorldService of(@NotNull final WorldSettings settings, @NotNull final Extensions extensions) {
        return of(settings, extensions, Services.none());
    }

    /**
     * Returns the world of settings with the contributions of the active modules, whose terms read project data
     * through services.
     *
     * @param settings   the settings
     * @param extensions the contributions to the world's extension points
     * @param services   the services every term's context answers with
     * @return the world
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static WorldService of(@NotNull final WorldSettings settings, @NotNull final Extensions extensions,
                                  @NotNull final Services services) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(services, "services");
        final Map<String, ConditionTerm> terms = new LinkedHashMap<>();
        for (final ConditionTerm term : BuiltInTerms.all()) {
            terms.put(WorldModule.ID.value() + "/" + term.name(), term);
        }
        for (final Contributed<ConditionTerm> term : extensions.of(WorldApi.CONDITION_TERMS)) {
            term.call(ConditionTerm::name).ifPresent(name -> terms.putIfAbsent(
                    term.contributor().value() + "/" + name, new ContributedTerm(term, name)));
        }
        final Map<String, SituationInput> inputs = new LinkedHashMap<>();
        for (final Contributed<SituationInput> input : extensions.of(WorldApi.SITUATION_INPUTS)) {
            inputs.putIfAbsent(input.contributor().value() + "/" + input.extension().name(), input.extension());
        }
        final List<CalendarPreset> presets = new ArrayList<>();
        presets.add(PLAIN);
        for (final Contributed<CalendarPreset> preset : extensions.of(WorldApi.CALENDAR_PRESETS)) {
            presets.add(preset.extension());
        }
        return new WorldService(settings, terms, inputs, presets, services);
    }

    /**
     * Reads the project's world settings: those of its world document, or {@link WorldSettings#EMPTY} if it has
     * none.
     *
     * @param documents the project's documents
     * @return the settings
     * @throws NullPointerException if {@code documents} is {@code null}
     */
    @NotNull
    public static WorldSettings settingsOf(@NotNull final ProjectDocuments documents) {
        final List<ProjectDocument<WorldSettings>> worlds = Objects.requireNonNull(documents, "documents")
                .documents(WorldApi.WORLD);
        return worlds.isEmpty() ? WorldSettings.EMPTY : worlds.getFirst().content();
    }

    /**
     * Returns the settings.
     *
     * @return the settings
     */
    @NotNull
    @Override
    public WorldSettings settings() {
        return this.settings;
    }

    /**
     * Returns the situation at the start of game day 0.
     *
     * @return the situation
     */
    @NotNull
    @Override
    public Situation start() {
        return this.situation(new GameTime(0, this.settings.calendar().day().start()));
    }

    /**
     * Returns the situation at a game time with every flag, variable and input at its start.
     *
     * @param time the game time
     * @return the situation
     */
    @NotNull
    @Override
    public Situation situation(@NotNull final GameTime time) {
        final GameDate date = this.settings.calendar().date(Objects.requireNonNull(time, "time").day());
        final Map<String, Boolean> flags = new LinkedHashMap<>();
        for (final FlagDeclaration flag : this.settings.flags()) {
            flags.put(flag.id(), flag.start());
        }
        final Map<String, VariableValue> variables = new LinkedHashMap<>();
        for (final VariableDeclaration variable : this.settings.variables()) {
            variables.put(variable.id(), variable.start());
        }
        final Map<String, String> inputs = new LinkedHashMap<>();
        this.inputs.forEach((id, input) -> inputs.put(id, input.initial()));
        return new Situation(time.minute(), date.weekday(), date.period(), date.dayOfPeriod(), flags, variables,
                inputs);
    }

    /**
     * Evaluates a condition and explains the outcome.
     *
     * @param condition the condition
     * @param situation the situation
     * @param scope     who and where
     * @return the explanation
     */
    @NotNull
    @Override
    public Explanation evaluate(@NotNull final Condition condition, @NotNull final Situation situation,
                                @NotNull final ConditionScope scope) {
        return this.evaluator.evaluate(condition, situation, scope);
    }

    /**
     * Evaluates a condition at a moment.
     *
     * @param condition the condition
     * @param moment    the moment of the game
     * @param scope     who and where the condition is asked for
     * @return the explanation
     */
    @NotNull
    @Override
    public Explanation evaluate(@NotNull final Condition condition, @NotNull final WorldMoment moment,
                                @NotNull final ConditionScope scope) {
        return this.evaluator.evaluate(condition, moment, scope);
    }

    /**
     * Finds the faults of a condition.
     *
     * @param condition the condition
     * @return the faults
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ConditionIssue> check(@NotNull final Condition condition) {
        return this.evaluator.check(condition);
    }

    /**
     * Returns the maps' variant values in a situation.
     *
     * @param situation the situation
     * @return the values by dimension
     */
    @NotNull
    @Override
    public VariantValues variantValues(@NotNull final Situation situation) {
        Objects.requireNonNull(situation, "situation");
        final Map<String, String> values = new LinkedHashMap<>();
        for (final VariantBinding binding : this.settings.bindings()) {
            final Optional<String> value = switch (binding.source()) {
                case PERIOD -> situation.period();
                case WEEKDAY -> Optional.of(situation.weekday());
                case INPUT -> Optional.ofNullable(situation.inputs().get(binding.name().orElseThrow()));
                case FLAG -> {
                    final String id = binding.name().orElseThrow();
                    yield this.settings.flag(id)
                            .map(flag -> situation.flags().getOrDefault(id, flag.start()) ? "on" : "off");
                }
            };
            value.filter(text -> !text.isEmpty()).ifPresent(text -> values.put(binding.dimension(), text));
        }
        return VariantValues.of(values);
    }

    /**
     * Returns the terms by id.
     *
     * @return the terms
     */
    @NotNull
    @Unmodifiable
    @Override
    public Map<String, ConditionTerm> terms() {
        return this.terms;
    }

    /**
     * Returns the situation inputs by id.
     *
     * @return the inputs
     */
    @NotNull
    @Unmodifiable
    @Override
    public Map<String, SituationInput> inputs() {
        return this.inputs;
    }

    /**
     * Returns the calendar presets.
     *
     * @return the presets
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<CalendarPreset> presets() {
        return this.presets;
    }
}
