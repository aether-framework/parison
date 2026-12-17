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
package de.splatgames.parison.dialog.check;

import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Truth;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Tells what can be said about a condition without knowing the world.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Settled {

    /**
     * How many different terms are tried in every combination.
     */
    static final int MAX_TERMS = 8;

    /**
     * How many parts the conditions may have together to be tried.
     */
    static final int MAX_PARTS = 64;

    /**
     * Not instantiable.
     */
    private Settled() {
    }

    /**
     * Answers a condition as if nothing were known.
     *
     * @param condition the condition
     * @return the answer if it is the same whatever is true, as far as each term can be seen by itself, otherwise
     *         {@link Truth#UNKNOWN}
     */
    @NotNull
    static Truth truth(@NotNull final Condition condition) {
        return truth(condition, Map.of());
    }

    /**
     * Tells whether one of several conditions is always true, such as one for a flag and one for its opposite.
     *
     * @param conditions the conditions
     * @return whether one is true in each case, or empty if there are too many cases to try
     */
    @NotNull
    static Optional<Boolean> isAnyAlways(@NotNull final Collection<Condition> conditions) {
        if (conditions.stream().anyMatch(condition -> truth(condition) == Truth.TRUE)) {
            return Optional.of(true);
        }
        final Map<Condition, Truth> terms = new LinkedHashMap<>();
        final Deque<Condition> open = new ArrayDeque<>(conditions);
        int parts = 0;
        while (!open.isEmpty()) {
            if (++parts > MAX_PARTS) {
                return Optional.empty();
            }
            switch (open.pop()) {
                case Condition.All(var inner) -> inner.forEach(open::push);
                case Condition.Any(var inner) -> inner.forEach(open::push);
                case Condition.Not(var inner) -> open.push(inner);
                case final Condition.Term term -> terms.put(term, Truth.UNKNOWN);
            }
        }
        if (terms.size() > MAX_TERMS) {
            return Optional.empty();
        }
        final List<Condition> names = new ArrayList<>(terms.keySet());
        for (int combination = 0; combination < 1 << names.size(); combination++) {
            for (int index = 0; index < names.size(); index++) {
                terms.put(names.get(index), Truth.of((combination >> index & 1) == 1));
            }
            if (conditions.stream().noneMatch(condition -> truth(condition, terms) == Truth.TRUE)) {
                return Optional.of(false);
            }
        }
        return Optional.of(true);
    }

    /**
     * Answers a condition.
     *
     * @param condition the condition; a document holds none that is nested deeply
     * @param terms     the answers of the terms; any other one is unknown
     * @return the answer
     */
    @NotNull
    private static Truth truth(@NotNull final Condition condition, @NotNull final Map<Condition, Truth> terms) {
        return switch (condition) {
            case Condition.All(var parts) -> Truth.all(parts.stream().map(part -> truth(part, terms)).toList());
            case Condition.Any(var parts) -> Truth.any(parts.stream().map(part -> truth(part, terms)).toList());
            case Condition.Not(var part) -> truth(part, terms).not();
            case final Condition.Term term -> terms.getOrDefault(term, Truth.UNKNOWN);
        };
    }
}
