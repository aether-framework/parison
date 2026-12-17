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

package de.splatgames.parison.world.api;

import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionIssue;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.extension.CalendarPreset;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.SituationInput;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The world of the project the caller works in: its calendar, flags and variables, and the evaluation of conditions
 * on them.
 *
 * <p>Another module asks for it with {@link WorldApi#WORLD_SERVICE} where it runs, such as in a check, an export or
 * the preview of a schedule:
 * {@snippet lang=java :
 * World world = services.find(WorldApi.WORLD_SERVICE).orElseThrow();
 * Situation evening = world.situation(GameTime.of(world.settings().calendar().day(), 3, 19 * 60));
 * Explanation why = world.evaluate(plan.when(), evening, ConditionScope.of(character));
 * }
 *
 * <p>Evaluation is three-valued: a term no active module provides, a broken parameter or a question the scope cannot
 * answer makes the term unknown, and unknown is combined by three-valued logic, never turned into false. Every
 * evaluation explains itself in the shape of the condition.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface World {

    /**
     * Returns the project's world settings, or {@link WorldSettings#EMPTY} if the project has none yet.
     *
     * @return the settings
     */
    @NotNull
    WorldSettings settings();

    /**
     * Returns the situation at the start of the game: the first minute of game day 0, every flag and variable at its
     * start value, every situation input at its initial choice.
     *
     * @return the situation
     */
    @NotNull
    Situation start();

    /**
     * Returns the situation at a game time with every flag and variable at its start value and every situation
     * input at its initial choice; a caller changes them with a copy of the situation.
     *
     * @param time the game time
     * @return the situation
     */
    @NotNull
    Situation situation(@NotNull final GameTime time);

    /**
     * Returns the moment at a game time, with the {@linkplain #situation(GameTime) situation} at that time and no fact
     * known. Changes are applied to it, such as those of a scene.
     *
     * @param time the game time
     * @return the moment
     */
    @NotNull
    default WorldMoment moment(@NotNull final GameTime time) {
        return WorldMoment.of(time, this.situation(time));
    }

    /**
     * Evaluates a condition and explains the outcome.
     *
     * @param condition the condition
     * @param situation the moment of the game
     * @param scope     who and where the condition is asked for
     * @return the explanation, whose {@link Explanation#truth()} is the outcome
     */
    @NotNull
    Explanation evaluate(@NotNull final Condition condition, @NotNull final Situation situation,
                         @NotNull final ConditionScope scope);

    /**
     * Evaluates a condition at a moment, whose facts the terms can ask for, and explains the outcome.
     *
     * @param condition the condition
     * @param moment    the moment of the game
     * @param scope     who and where the condition is asked for
     * @return the explanation, whose {@link Explanation#truth()} is the outcome
     */
    @NotNull
    Explanation evaluate(@NotNull final Condition condition, @NotNull final WorldMoment moment,
                         @NotNull final ConditionScope scope);

    /**
     * Evaluates a condition without keeping the explanation.
     *
     * @param condition the condition
     * @param situation the moment of the game
     * @param scope     who and where the condition is asked for
     * @return the outcome
     */
    @NotNull
    default Truth test(@NotNull final Condition condition, @NotNull final Situation situation,
                       @NotNull final ConditionScope scope) {
        return this.evaluate(condition, situation, scope).truth();
    }

    /**
     * Finds the faults of a condition that need no situation: terms no active module provides, broken parameters,
     * keys the calendar does not have, flags and variables that are not declared.
     *
     * @param condition the condition
     * @return the faults, in the order of the condition; empty if none
     */
    @NotNull
    @Unmodifiable
    List<ConditionIssue> check(@NotNull final Condition condition);

    /**
     * Returns the maps' variant values in a situation, by the settings' variant bindings.
     *
     * @param situation the situation
     * @return the variant values; dimensions whose source the situation lacks are left out
     */
    @NotNull
    VariantValues variantValues(@NotNull final Situation situation);

    /**
     * Returns the condition terms of the world and of every active module.
     *
     * @return the terms by id, {@code <module id>/<name>}, the world's own first
     */
    @NotNull
    @Unmodifiable
    Map<String, ConditionTerm> terms();

    /**
     * Returns the situation inputs active modules contribute, such as the weather.
     *
     * @return the inputs by id, {@code <module id>/<name>}
     */
    @NotNull
    @Unmodifiable
    Map<String, SituationInput> inputs();

    /**
     * Returns the calendar presets: the world's plain calendar first, then those of active modules.
     *
     * @return the presets
     */
    @NotNull
    @Unmodifiable
    List<CalendarPreset> presets();
}
