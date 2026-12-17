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

package de.splatgames.parison.world.term;

import de.splatgames.parison.world.api.extension.ConditionTerm;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The world's own condition terms: the time of day, the weekday, the season or month, the day of the season or
 * month, a flag, a variable and a place.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.world.api.condition.Terms
 */
public final class BuiltInTerms {

    /**
     * The terms, created once; they are immutable.
     */
    @NotNull
    private static final List<ConditionTerm> ALL = List.of(new TimeTerm(), KeyTerm.weekday(), KeyTerm.period(),
            new PeriodDayTerm(), new FlagTerm(), new VariableTerm(), new AtTerm());

    /**
     * Not instantiable.
     */
    private BuiltInTerms() {
        // Utility class.
    }

    /**
     * Returns the world's own terms, by name in the module {@code core.world}.
     *
     * @return the terms
     */
    @NotNull
    @Unmodifiable
    public static List<ConditionTerm> all() {
        return ALL;
    }
}
