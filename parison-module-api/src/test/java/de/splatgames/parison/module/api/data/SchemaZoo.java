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

package de.splatgames.parison.module.api.data;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.tool.ToolField;
import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.ObjectNode;

/**
 * Record types of every shape the derivation supports, each with its derived codec and schema, for the tests that
 * check that the two agree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaZoo {

    /**
     * Every record type of the zoo with its codec and schema.
     */
    @NotNull
    static final List<Entry> ENTRIES = List.of(
            entry(Scalars.class),
            entry(Bounded.class),
            entry(Kinds.class),
            entry(Tree.class),
            entry(Forest.class),
            entry(Wrappers.class),
            entry(Deep.class));

    /**
     * Prevents instantiation; the class only holds the zoo.
     */
    private SchemaZoo() {
    }

    /**
     * Derives the codec and the schema of one type.
     *
     * @param type the record type
     * @return the entry
     */
    @NotNull
    private static Entry entry(@NotNull final Class<? extends Record> type) {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        return new Entry(type, RecordCodecs.exact(lookup, type),
                RecordSchemas.derive(lookup, type));
    }

    /**
     * One type of the zoo.
     *
     * @param type   the record type
     * @param codec  its derived codec
     * @param schema its derived schema
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(@NotNull Class<? extends Record> type, @NotNull Codec<? extends Record> codec,
                 @NotNull ObjectNode schema) {

        /**
         * Names the type.
         *
         * @return the simple name
         */
        @NotNull
        @Override
        public String toString() {
            return this.type.getSimpleName();
        }
    }

    /**
     * A color.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Color {

        /**
         * Red.
         */
        RED,

        /**
         * Green.
         */
        GREEN,

        /**
         * Blue.
         */
        BLUE
    }

    /**
     * Every scalar type.
     *
     * @param flag    a boolean
     * @param tiny    a byte
     * @param small   a short
     * @param count   an int
     * @param big     a long
     * @param ratio   a float
     * @param precise a double
     * @param name    a string
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Scalars(boolean flag, byte tiny, short small, int count, long big, float ratio, double precise,
                   @NotNull String name) {
    }

    /**
     * Wrapper types, required like the primitives.
     *
     * @param flag  a boolean
     * @param count an int
     * @param big   a long
     * @param real  a double
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Wrappers(@NotNull Boolean flag, @NotNull Integer count, @NotNull Long big, @NotNull Double real) {
    }

    /**
     * Every kind of bound.
     *
     * @param limit   a bounded int
     * @param code    a bounded text
     * @param tags    a bounded list of bounded texts
     * @param weights a bounded map of bounded numbers
     * @param note    an optional bounded text
     * @param ratio   a bounded double
     * @param offset  a negative range
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Bounded(@ToolField(value = "A limit", min = 1, max = 200) int limit,
                   @ToolField(value = "A code", maxLength = 3) @NotNull String code,
                   @ToolField(value = "Tags", maxItems = 3, maxLength = 2) @NotNull List<String> tags,
                   @ToolField(value = "Weights", maxItems = 2, min = -1, max = 1) @NotNull Map<String, Long> weights,
                   @ToolField(value = "A note", maxLength = 4) @NotNull Optional<String> note,
                   @ToolField(value = "A ratio", min = 0, max = 1) double ratio,
                   @ToolField(value = "An offset", min = -5, max = -2) short offset) {
    }

    /**
     * Enums, lists, maps, optionals and nested records.
     *
     * @param color  an enum
     * @param colors a list of enums
     * @param grid   a map of lists
     * @param inner  an optional record
     * @param inners a list of records
     * @param lists  a list of lists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Kinds(@NotNull Color color, @NotNull List<Color> colors, @NotNull Map<String, List<Integer>> grid,
                 @NotNull Optional<Inner> inner, @NotNull List<Inner> inners, @NotNull List<List<Boolean>> lists) {
    }

    /**
     * A record inside another.
     *
     * @param name a string
     * @param size an optional int
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Inner(@NotNull String name, @NotNull Optional<Integer> size) {
    }

    /**
     * A record that contains itself: the root refers to itself.
     *
     * @param label    a string
     * @param children the record itself, in a list
     * @param parent   the record itself, optional
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Tree(@NotNull String label, @NotNull List<Tree> children, @NotNull Optional<Tree> parent) {
    }

    /**
     * A record whose nested record contains itself, which goes under {@code $defs}.
     *
     * @param nodes the nested records
     * @param top   one of them, optional
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Forest(@NotNull List<Node> nodes, @NotNull Optional<Node> top) {
    }

    /**
     * A record that contains itself, not at the root.
     *
     * @param id   a string
     * @param kids the record itself, in a map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Node(@NotNull String id, @NotNull Map<String, Node> kids) {
    }

    /**
     * Records three levels deep, the same record twice.
     *
     * @param first  a nested record
     * @param second the same nested record again
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Deep(@NotNull Middle first, @NotNull Optional<Middle> second) {
    }

    /**
     * The middle level.
     *
     * @param inner a record
     * @param count an int
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Middle(@NotNull Inner inner, long count) {
    }
}
