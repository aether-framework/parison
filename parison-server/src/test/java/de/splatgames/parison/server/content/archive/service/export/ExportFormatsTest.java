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

package de.splatgames.parison.server.content.archive.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks when formats of one document type would write over each other, and how stored export settings and a
 * request's one-format choices are read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportFormatsTest {

    @Test
    @DisplayName("formats collide on the same extension in any case, and on two directories or extensionless files")
    void findsCollisions() {
        final ExportFormats.Option tmx = option("tmx", ExportShape.file("map.tmx"));
        final ExportFormats.Option world = option("world", ExportShape.directory());

        assertThatCode(() -> ExportFormats.requireNoCollision("acme.maps:map", List.of(tmx, world,
                option("json", ExportShape.file("map.json"))))).doesNotThrowAnyException();
        assertThatThrownBy(() -> ExportFormats.requireNoCollision("acme.maps:map", List.of(tmx,
                option("tmx-old", ExportShape.file("data/MAP.TMX")))))
                .isInstanceOfSatisfying(ApiException.class, problem -> {
                    assertThat(problem.type()).isEqualTo(ProblemType.FORMAT_COLLISION);
                    assertThat(problem.getMessage()).isEqualTo("The formats tmx and tmx-old of acme.maps:map would "
                            + "both write <name>.tmx beside each document; choose one of them");
                });
        assertThatThrownBy(() -> ExportFormats.requireNoCollision("acme.maps:map", List.of(world,
                option("notes", ExportShape.file("NOTES")))))
                .isInstanceOf(ApiException.class)
                .hasMessage("The formats world and notes of acme.maps:map would both write a directory or file "
                        + "without extension named <name> beside each document; choose one of them");
    }

    @Test
    @DisplayName("saved settings that collide since a module changed keep the first format and leave out the later")
    void savedSettingsDropLaterCollisions() {
        final ExportFormats.Option tmx = option("tmx", ExportShape.file("map.tmx"));
        final ExportFormats.Option world = option("world", ExportShape.file("world/map.TMX"));
        final ExportFormats.Option json = option("json", ExportShape.file("map.json"));

        assertThat(ExportFormats.withoutCollisions("acme.maps:map", List.of(tmx, world, json)))
                .containsExactly(tmx, json);
        assertThat(ExportFormats.withoutCollisions("acme.maps:map", List.of(world, tmx))).containsExactly(world);
    }

    @Test
    @DisplayName("a contributed format answers its name and shape as it said when contributed, not again")
    void contributedOptionsUseTheSnapshot() {
        final Fickle fickle = new Fickle();
        final ExportFormats.Option option = new ExportFormats.Option(fickle, ContributedFormat.of(
                DocumentType.of(ModuleId.of("acme.maps"), "map", Object.class), new DataVersion(1),
                ModuleId.of("acme.npc"), fickle));
        fickle.broken = true;

        assertThat(option.name()).isEqualTo("fickle");
        assertThat(option.shape()).isEqualTo(ExportShape.file("fickle.txt"));
        assertThat(option.contributor()).isEqualTo(ModuleId.of("acme.npc"));
    }

    @Test
    @DisplayName("reads stored settings as lists, a single name as a list of it and none as the empty list")
    void readsStoredSettings() {
        assertThat(ExportProfiles.parse("{\"b:t\":[\"csv\",\"tsv\"],\"a:t\":\"yaml\",\"c:t\":\"none\",\"d:t\":[],"
                + "\"e:t\":7}")).containsExactly(Map.entry("a:t", List.of("yaml")), Map.entry("b:t",
                List.of("csv", "tsv")), Map.entry("c:t", List.of()), Map.entry("d:t", List.of()));
        assertThat(ExportProfiles.parse("not json")).isEmpty();
    }

    @Test
    @DisplayName("turns one format per type into lists, none into the empty list, and refuses a missing value")
    void turnsSingleChoicesIntoLists() {
        final Map<String, String> missing = new HashMap<>();
        missing.put("a:t", null);

        assertThat(ExportFormats.lists(Map.of("a:t", "csv", "b:t", "none"))).containsOnly(
                Map.entry("a:t", List.of("csv")), Map.entry("b:t", List.of()));
        assertThat(ExportFormats.lists(null)).isEmpty();
        assertThatThrownBy(() -> ExportFormats.lists(missing)).isInstanceOf(ApiException.class);
    }

    /**
     * Returns an own format of a given name and shape.
     *
     * @param name  the name
     * @param shape the shape
     * @return the format as an option
     */
    @NotNull
    private static ExportFormats.Option option(@NotNull final String name, @NotNull final ExportShape shape) {
        return new ExportFormats.Option(new Shaped(name, shape), null);
    }

    /**
     * A format that fails once it is broken, to show that what was asked when contributed is kept.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Fickle implements DocumentFormat<Object> {

        /**
         * Whether the format fails from now on.
         */
        private boolean broken;

        /**
         * Creates the format, working.
         */
        Fickle() {
        }

        /**
         * Returns the name, or fails once broken.
         *
         * @return {@code fickle}
         * @throws IllegalStateException once broken
         */
        @NotNull
        @Override
        public String name() {
            this.failIfBroken();
            return "fickle";
        }

        /**
         * Returns the display name.
         *
         * @return {@code Fickle}
         */
        @NotNull
        @Override
        public String displayName() {
            return "Fickle";
        }

        /**
         * Returns the shape, or fails once broken.
         *
         * @return the shape of {@code fickle.txt}
         * @throws IllegalStateException once broken
         */
        @NotNull
        @Override
        public ExportShape shape() {
            this.failIfBroken();
            return ExportShape.file("fickle.txt");
        }

        /**
         * Writes nothing.
         *
         * @param content the content
         * @return no files
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Object content) {
            return FileSet.empty();
        }

        /**
         * Fails once the format is broken.
         *
         * @throws IllegalStateException once broken
         */
        private void failIfBroken() {
            if (this.broken) {
                throw new IllegalStateException("broken");
            }
        }
    }

    /**
     * A format that only has a name and a shape.
     *
     * @param name  the name
     * @param shape the shape
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Shaped(@NotNull String name, @NotNull ExportShape shape) implements DocumentFormat<Object> {

        /**
         * Returns the name as display name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String displayName() {
            return this.name;
        }

        /**
         * Writes nothing.
         *
         * @param content the content
         * @return no files
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Object content) {
            return FileSet.empty();
        }
    }
}
