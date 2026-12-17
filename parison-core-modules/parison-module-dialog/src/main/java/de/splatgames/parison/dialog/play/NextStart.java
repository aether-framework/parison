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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.effect.WorldOverride;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;

/**
 * What to assume at the start of the next play so that it goes on where this one stands still.
 *
 * <p>It holds the time, the inputs, the flags and variables the play met and the facts that are known, each as it is
 * where the play stopped; flags and variables of a world the person may not read and facts about what they may not see
 * are left out, so the start tells no more than the play did.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NextStart {

    /**
     * Not instantiable.
     */
    private NextStart() {
    }

    /**
     * Returns what to assume to go on from where a play stands still.
     *
     * @param end    what is true where it stands still
     * @param hidden the worlds the person may not read, and the flags and variables the play met
     * @param seen   tells whether the person may see what a fact is about
     * @return what to assume
     */
    @NotNull
    static WorldOverride of(@NotNull final WorldMoment end, @NotNull final HiddenWorld hidden,
                            @NotNull final Predicate<String> seen) {
        final Situation now = end.situation();
        final WorldOverride.Builder start = WorldOverride.builder().minute(now.minute()).weekday(now.weekday());
        now.period().ifPresent(period -> {
            start.period(period);
            if (now.dayOfPeriod() >= 1) {
                start.dayOfPeriod(now.dayOfPeriod());
            }
        });
        for (final FlagRef flag : hidden.toldFlags()) {
            final Boolean on = now.flags().get(flag.flag());
            if (on != null) {
                start.flag(flag, on);
            }
        }
        for (final VariableRef variable : hidden.toldVariables()) {
            if (end.isResolved(variable.variable()) && now.variables().containsKey(variable.variable())) {
                start.variable(variable, now.variables().get(variable.variable()));
            }
        }
        now.inputs().forEach(start::input);
        end.facts().forEach((fact, value) -> value.value().filter(known -> seen.test(fact.subject()))
                .ifPresent(known -> start.fact(fact, known)));
        return start.build();
    }
}
