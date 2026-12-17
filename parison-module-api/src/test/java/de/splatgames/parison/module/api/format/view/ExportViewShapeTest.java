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

package de.splatgames.parison.module.api.format.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the shape of an export view: what a format may read of it, and which of that a later minor lost.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportViewShapeTest {

    /**
     * The prefix of the test's nested type names.
     */
    private static final String HERE = ExportViewShapeTest.class.getName() + "$";

    /**
     * The shape of {@link Card} as a format written against the first minor read it: before {@code title} and the
     * look {@code Painted} were added.
     */
    private static final String FIRST_MINOR = """
            # card view 1.0
            view %1$sCard
            record %1$sCard key: java.lang.String
            record %1$sCard kind: %1$sKind
            record %1$sCard items: java.util.List<%1$sItem>
            record %1$sCard look: %1$sLook
            record %1$sCard tags: java.util.Map<java.lang.String, java.lang.Integer>
            record %1$sItem name: java.lang.String
            enum %1$sKind PERSON
            enum %1$sKind ANIMAL
            sealed %1$sLook %1$sSheet
            record %1$sSheet file: java.lang.String

            """.formatted(HERE);

    @Test
    @DisplayName("lists the root, every component of every reachable record, enum constants and permitted types")
    void describesReachableTypes() {
        final ExportViewShape shape = ExportViewShape.of(Card.class);

        assertThat(shape.lines()).contains("view " + HERE + "Card",
                "record " + HERE + "Card title: java.util.Optional<java.lang.String>",
                "record " + HERE + "Card items: java.util.List<" + HERE + "Item>",
                "record " + HERE + "Item name: java.lang.String",
                "enum " + HERE + "Kind PLANT",
                "sealed " + HERE + "Look " + HERE + "Painted",
                "record " + HERE + "Painted color: int");
        assertThat(shape.lines()).isSorted().doesNotHaveDuplicates();
        assertThat(shape.lines()).noneMatch(line -> line.startsWith("record java."));
        assertThat(ExportViewShape.parse(shape.text())).isEqualTo(shape);
        assertThat(shape.text()).endsWith("\n");
    }

    @Test
    @DisplayName("a later minor that only adds components, constants and permitted types loses nothing")
    void additiveGrowthLosesNothing() {
        final ExportViewShape first = ExportViewShape.parse(FIRST_MINOR);

        assertThat(ExportViewShape.of(Card.class).lostSince(first)).isEmpty();
        assertThat(first.lostSince(ExportViewShape.of(Card.class))).isNotEmpty();
    }

    @Test
    @DisplayName("names every removed component, changed type, removed constant and renamed root")
    void namesWhatWasLost() {
        final ExportViewShape earlier = ExportViewShape.parse(FIRST_MINOR
                + "record " + HERE + "Card note: java.lang.String\n"
                + "record " + HERE + "Item count: long\n"
                + "enum " + HERE + "Kind ROBOT\n"
                + "view " + HERE + "Ticket\n");

        assertThat(ExportViewShape.of(Card.class).lostSince(earlier)).containsExactly(
                "enum " + HERE + "Kind ROBOT",
                "record " + HERE + "Card note: java.lang.String",
                "record " + HERE + "Item count: long",
                "view " + HERE + "Ticket");
    }

    @Test
    @DisplayName("refuses a text with a line that is no shape line, and a class that is no record")
    void refusesMalformedInput() {
        assertThatThrownBy(() -> ExportViewShape.parse("view a.B\nsomething else\n"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("line 2");
        assertThatThrownBy(() -> ExportViewShape.parse("# only a comment\n"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("view");
        @SuppressWarnings({"unchecked", "rawtypes"})
        final Class<? extends Record> notRecord = (Class) String.class;
        assertThatThrownBy(() -> ExportViewShape.of(notRecord)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * The view of the tests in its current minor.
     *
     * @param key   the key
     * @param kind  the kind
     * @param items the items
     * @param look  the look
     * @param tags  numbers by tag
     * @param title the title, added in the second minor
     * @param self  a nested card, to show that cycles end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Card(@NotNull String key, @NotNull Kind kind, @NotNull List<Item> items, @NotNull Look look,
                       @NotNull Map<String, Integer> tags, @NotNull Optional<String> title,
                       @NotNull Optional<Card> self) {
    }

    /**
     * An item of a card.
     *
     * @param name the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Item(@NotNull String name) {
    }

    /**
     * The kind of a card; {@code PLANT} came with the second minor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {
        /**
         * A person.
         */
        PERSON,
        /**
         * An animal.
         */
        ANIMAL,
        /**
         * A plant.
         */
        PLANT
    }

    /**
     * The look of a card; {@link Painted} came with the second minor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Look permits Sheet, Painted {
    }

    /**
     * A look from a sheet.
     *
     * @param file the file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sheet(@NotNull String file) implements Look {
    }

    /**
     * A painted look.
     *
     * @param color the color
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Painted(int color) implements Look {
    }
}
