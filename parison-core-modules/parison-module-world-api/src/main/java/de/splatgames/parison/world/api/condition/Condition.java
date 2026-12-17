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

package de.splatgames.parison.world.api.condition;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * A condition on the game's state, such as "a weekday, before noon, and it does not rain": terms combined with all,
 * any and not.
 *
 * <p>A term names what it tests by its id, {@code <module id>/<name>}, which the World module and other modules
 * contribute as {@link de.splatgames.parison.world.api.extension.ConditionTerm}s, names its {@link Subject}, and
 * carries its parameters as JSON values the term defines. A condition is data: it is evaluated against a
 * {@link de.splatgames.parison.world.api.situation.Situation}, never run.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface Condition permits Condition.All, Condition.Any, Condition.Not, Condition.Term {

    /**
     * The codec of stored conditions: {@code {"all": [...]}}, {@code {"any": [...]}}, {@code {"not": {...}}} and
     * {@code {"term": "<module id>/<name>", "subject": ..., "params": {...}}}. It refuses nesting deeper than 32 and
     * marks the flags, variables and places the world's own terms name as references.
     */
    @NotNull
    Codec<Condition> CODEC = new ConditionJson.Json<>(ConditionJson::write,
            node -> ConditionJson.read(node, 0), "condition");

    /**
     * The JSON Schema of the form {@link #CODEC} reads, for tools that send conditions as JSON.
     */
    @NotNull
    JsonNode SCHEMA = ConditionJson.schema();

    /**
     * The condition that always holds: all of nothing.
     */
    @NotNull
    Condition ALWAYS = new All(List.of());

    /**
     * Holds when every one of its conditions holds; with none, it always holds.
     *
     * @param conditions the conditions, in the order they are shown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record All(@NotNull @Unmodifiable List<Condition> conditions) implements Condition {

        /**
         * Copies the conditions.
         *
         * @throws NullPointerException if {@code conditions} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public All {
            conditions = List.copyOf(conditions);
        }
    }

    /**
     * Holds when at least one of its conditions holds; with none, it never holds.
     *
     * @param conditions the conditions, in the order they are shown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Any(@NotNull @Unmodifiable List<Condition> conditions) implements Condition {

        /**
         * Copies the conditions.
         *
         * @throws NullPointerException if {@code conditions} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Any {
            conditions = List.copyOf(conditions);
        }
    }

    /**
     * Holds when its condition does not.
     *
     * @param condition the negated condition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Not(@NotNull Condition condition) implements Condition {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code condition} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Not {
            Objects.requireNonNull(condition, "condition");
        }
    }

    /**
     * One test of a contributed kind, such as "the season is winter".
     *
     * @param term    the term's id, {@code <module id>/<name>}, such as {@code core.world/season}
     * @param subject whom or what the term asks about
     * @param params  the term's parameters by name, in the order of insertion; the term defines them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Term(@NotNull String term, @NotNull Subject subject, @NotNull @Unmodifiable Map<String, JsonNode> params)
            implements Condition {

        /**
         * Validates the id and copies the parameters, deeply.
         *
         * @throws NullPointerException     if a component or a key or value of {@code params} is {@code null}
         * @throws IllegalArgumentException if {@code term} is not {@code <module id>/<name>} or a parameter's name
         *                                  is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Term {
            Objects.requireNonNull(term, "term");
            Objects.requireNonNull(subject, "subject");
            Objects.requireNonNull(params, "params");
            if (!isValidId(term)) {
                throw new IllegalArgumentException("A term is named <module id>/<name>, unlike \"" + term + "\"");
            }
            final Map<String, JsonNode> copy = new LinkedHashMap<>();
            params.forEach((name, value) -> {
                if (Objects.requireNonNull(name, "name").isEmpty()) {
                    throw new IllegalArgumentException("A term's parameter has a name");
                }
                copy.put(name, Objects.requireNonNull(value, "value").deepCopy());
            });
            params = Collections.unmodifiableMap(copy);
        }

        /**
         * Tells whether a text is a valid term id.
         *
         * @param id the text
         * @return {@code true} for ids such as {@code core.world/season}
         * @throws NullPointerException if {@code id} is {@code null}
         */
        @Contract(pure = true)
        public static boolean isValidId(@NotNull final String id) {
            final int slash = Objects.requireNonNull(id, "id").indexOf('/');
            return slash > 0 && ModuleId.isValid(id.substring(0, slash))
                    && ExtensionPoint.isValidName(id.substring(slash + 1));
        }

        /**
         * Returns the parameters, as copies a caller may change.
         *
         * @return the parameters by name
         */
        @NotNull
        @Override
        public Map<String, JsonNode> params() {
            final Map<String, JsonNode> copy = new LinkedHashMap<>();
            this.params.forEach((name, value) -> copy.put(name, value.deepCopy()));
            return Collections.unmodifiableMap(copy);
        }
    }
}
