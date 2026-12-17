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

import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.declaration.VariableValue.TextValue;
import de.splatgames.parison.world.api.effect.WorldMoment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What is true, by names, and what is different from the start.
 *
 * @param now     what is true now
 * @param before  what was true at the start, of everything in {@code changed}
 * @param changed the names of what is different, sorted
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ToldWorld(@NotNull @Unmodifiable Map<String, VariableValue> now,
                 @NotNull @Unmodifiable Map<String, VariableValue> before,
                 @NotNull @Unmodifiable List<String> changed) {

    /**
     * Compares two moments.
     *
     * @param start  what was true at the start
     * @param now    what is true now
     * @param seen   tells whether the person may see what a fact is about; asked once for each
     * @param hidden the worlds the person may not read
     * @return the difference, without the facts they may not see and the flags and variables of hidden worlds
     */
    @NotNull
    static ToldWorld of(@NotNull final WorldMoment start, @NotNull final WorldMoment now,
                        @NotNull final Predicate<String> seen, @NotNull final HiddenWorld hidden) {
        final Map<String, Boolean> asked = new HashMap<>();
        final Predicate<String> once = subject -> asked.computeIfAbsent(subject, seen::test);
        final SortedMap<String, VariableValue> first = names(start, once, hidden);
        final SortedMap<String, VariableValue> last = names(now, once, hidden);
        final TreeSet<String> names = new TreeSet<>(first.keySet());
        names.addAll(last.keySet());
        final List<String> changed = new ArrayList<>();
        final Map<String, VariableValue> before = new TreeMap<>();
        for (final String name : names) {
            final VariableValue was = first.get(name);
            if (was == null || !was.equals(last.get(name))) {
                changed.add(name);
                if (was != null) {
                    before.put(name, was);
                }
            }
        }
        return new ToldWorld(last, before, List.copyOf(changed));
    }

    /**
     * Names everything that is known in a moment.
     *
     * @param moment the moment
     * @param seen   tells whether the person may see what a fact is about
     * @param hidden the worlds the person may not read
     * @return the values by their names
     */
    @NotNull
    private static SortedMap<String, VariableValue> names(@NotNull final WorldMoment moment,
                                                          @NotNull final Predicate<String> seen,
                                                          @NotNull final HiddenWorld hidden) {
        final SortedMap<String, VariableValue> names = new TreeMap<>();
        names.put("minute", new IntegerValue(moment.situation().minute()));
        names.put("weekday", new TextValue(moment.situation().weekday()));
        moment.situation().period().ifPresent(period -> names.put("period", new TextValue(period)));
        moment.situation().flags().forEach((flag, on) -> {
            if (!hidden.hidesState()) {
                names.put("flag:" + flag, new IntegerValue(on ? 1 : 0));
            }
        });
        moment.situation().variables().forEach((variable, value) -> {
            // Of a variable that something unknown was added to, the old value is no longer true.
            if (moment.isResolved(variable) && !hidden.hidesState()) {
                names.put("variable:" + variable, value);
            }
        });
        moment.situation().inputs().forEach((input, value) -> names.put("input:" + input, new TextValue(value)));
        moment.facts().forEach((fact, value) -> value.value().filter(known -> seen.test(fact.subject()))
                .ifPresent(known -> names.put("fact:" + fact, known)));
        return names;
    }
}
