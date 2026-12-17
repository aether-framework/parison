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

package de.splatgames.parison.server.content.archive.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.format.ExportShape;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks where folders and format files go in an archive.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArchiveLayoutTest {

    @Test
    @DisplayName("a format with one file becomes <name>.<extension>, one with several a directory <name>/")
    void placesOneFileAndSeveral() {
        final ArchiveLayout.Layout layout = ArchiveLayout.of(List.of(folder(1, null, "Sonnenbach")), List.of(
                document(2, 1, "Signposts", "translations.csv"),
                document(3, 1, "Dialogue", "en.yaml", "de.yaml"),
                document(4, null, "Readme", "notes"),
                document(5, null, "Nothing")));

        assertThat(layout.folders()).containsEntry(id(1), "Sonnenbach");
        assertThat(layout.files().get(id(2))).containsExactly("Sonnenbach/Signposts.csv");
        assertThat(layout.files().get(id(3))).containsExactly("Sonnenbach/Dialogue/en.yaml",
                "Sonnenbach/Dialogue/de.yaml");
        assertThat(layout.files().get(id(4))).as("a file without an extension").containsExactly("Readme");
        assertThat(layout.files()).as("a document without a format takes no place").doesNotContainKey(id(5));
        assertThat(layout.empty()).isEmpty();
    }

    @Test
    @DisplayName("a document in several formats claims one path per format, each by its own shape, numbered apart from "
            + "other entries")
    void placesEveryFormatOfADocument() {
        final ArchiveLayout.Layout layout = ArchiveLayout.of(List.of(folder(1, null, "Maps")), List.of(
                new ArchiveLayout.Document(id(2), id(1), "Harbor", List.of(
                        new ArchiveLayout.Output(ExportShape.file("map.tmx"), List.of("map.tmx")),
                        new ArchiveLayout.Output(ExportShape.directory(), List.of("world.world", "chunks/0-0.tmx")),
                        new ArchiveLayout.Output(ExportShape.directory(), List.of()))),
                new ArchiveLayout.Document(id(3), id(1), "Harbor", List.of(
                        new ArchiveLayout.Output(ExportShape.file("map.tmx"), List.of("map.tmx"))))));

        assertThat(layout.outputs().get(id(2))).containsExactly(List.of("Maps/Harbor.tmx"),
                List.of("Maps/Harbor/world.world", "Maps/Harbor/chunks/0-0.tmx"), List.of());
        assertThat(layout.files().get(id(2))).containsExactly("Maps/Harbor.tmx", "Maps/Harbor/world.world",
                "Maps/Harbor/chunks/0-0.tmx");
        assertThat(layout.files().get(id(3))).containsExactly("Maps/Harbor (2).tmx");
        assertThat(layout.empty()).as("a third format that wrote an empty directory, numbered").containsExactly(
                "Maps/Harbor (2)/");
    }

    @Test
    @DisplayName("nests folders and escapes every name for Windows, macOS and Linux")
    void nestsAndEscapes() {
        final ArchiveLayout.Layout layout = ArchiveLayout.of(List.of(folder(1, null, "Chapters"),
                folder(2, 1, "01: Awakening?"), folder(3, 2, "CON"), folder(4, null, "Ende.")), List.of(
                document(5, 3, "Fragen?", "translations.csv"), document(6, 2, "aux", "data/table.csv")));

        assertThat(layout.folders()).containsEntry(id(2), "Chapters/01_ Awakening_")
                .containsEntry(id(3), "Chapters/01_ Awakening_/CON_").containsEntry(id(4), "Ende");
        assertThat(layout.files().get(id(5))).containsExactly("Chapters/01_ Awakening_/CON_/Fragen_.csv");
        assertThat(layout.files().get(id(6))).as("one file keeps only its extension")
                .containsExactly("Chapters/01_ Awakening_/aux_.csv");
        assertThat(layout.empty()).containsExactly("Ende/");
    }

    @Test
    @DisplayName("keeps apart entries whose paths clash after escaping or in letter case, the older one plain")
    void numbersClashesById() {
        final ArchiveLayout.Layout layout = ArchiveLayout.of(List.of(folder(3, null, "A_"), folder(1, null, "A?"),
                folder(2, null, "a?"), folder(9, null, "Notes.csv")), List.of(document(4, null, "Table", "x.csv"),
                document(5, null, "Table", "y.CSV"), document(6, null, "TABLE", "z.csv"),
                document(10, null, "Notes", "n.csv"),
                document(7, null, "Texts", "en.yaml", "de.yaml"), document(8, null, "texts", "t.yaml", "u.yaml")));

        assertThat(layout.folders()).containsEntry(id(1), "A_").containsEntry(id(2), "a_ (2)")
                .containsEntry(id(3), "A_ (3)");
        assertThat(layout.files().get(id(4))).containsExactly("Table.csv");
        assertThat(layout.files().get(id(5))).containsExactly("Table (2).CSV");
        assertThat(layout.files().get(id(6))).containsExactly("TABLE (3).csv");
        assertThat(layout.folders()).as("a folder and a file clash too").containsEntry(id(9), "Notes.csv");
        assertThat(layout.files().get(id(10))).containsExactly("Notes (2).csv");
        assertThat(layout.files().get(id(7))).containsExactly("Texts/en.yaml", "Texts/de.yaml");
        assertThat(layout.files().get(id(8))).containsExactly("texts (2)/t.yaml", "texts (2)/u.yaml");
    }

    @Test
    @DisplayName("never gives an entry at the top the path of project.json or .parison")
    void keepsParisonsOwnPaths() {
        final ArchiveLayout.Layout layout = ArchiveLayout.of(List.of(folder(1, null, ".parison"),
                folder(2, 1, ".parison")), List.of(document(3, null, "Project", "a.json"),
                document(4, 1, "project", "b.json")));

        assertThat(layout.folders()).containsEntry(id(1), ".parison (2)").containsEntry(id(2), ".parison (2)/.parison");
        assertThat(layout.files().get(id(3))).containsExactly("Project (2).json");
        assertThat(layout.files().get(id(4))).as("below the top the names are free")
                .containsExactly(".parison (2)/project.json");
    }

    @Test
    @DisplayName("writes a directory entry only for folders with nothing below them")
    void listsEmptyFolders() {
        final ArchiveLayout.Layout layout = ArchiveLayout.of(List.of(folder(1, null, "Chapters"),
                folder(2, 1, "02 The Coast"), folder(3, 1, "01 Awakening"), folder(4, null, "Notes")), List.of(
                document(5, 3, "Harbor", "a.csv"), document(6, 4, "Plain")));

        assertThat(layout.empty()).containsExactly("Chapters/02 The Coast/", "Notes/");
    }

    @Test
    @DisplayName("refuses folders outside the export or inside each other")
    void refusesBrokenTrees() {
        assertThatThrownBy(() -> ArchiveLayout.of(List.of(folder(1, 9, "Lost")), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ArchiveLayout.of(List.of(), List.of(document(2, 9, "Lost", "a.csv"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ArchiveLayout.of(List.of(folder(1, 2, "A"), folder(2, 1, "B")), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("places by the declared shape: a directory stays a directory with one file or none")
    void placesByShape() {
        final ArchiveLayout.Layout layout = ArchiveLayout.of(List.of(), List.of(
                directory(1, "Dialogue", "en.yaml"), directory(2, "Empty"),
                new ArchiveLayout.Document(id(3), null, "Signs", ExportShape.file("data/translations.csv"),
                        List.of("data/translations.csv"))));

        assertThat(layout.files().get(id(1))).containsExactly("Dialogue/en.yaml");
        assertThat(layout.files().get(id(2))).isEmpty();
        assertThat(layout.files().get(id(3))).containsExactly("Signs.csv");
        assertThat(layout.empty()).containsExactly("Empty/");
    }

    @Test
    @DisplayName("places kept files by their own names, numbering a clash before the extension")
    void placesKeptFiles() {
        final ArchiveLayout.Layout layout = ArchiveLayout.of(List.of(folder(1, null, "Art")), List.of(
                document(2, 1, "logo", "x.png")), List.of(new ArchiveLayout.Kept(id(3), id(1), "logo.png"),
                new ArchiveLayout.Kept(id(4), null, "notes?.txt"), new ArchiveLayout.Kept(id(5), null, "a.b?c"),
                new ArchiveLayout.Kept(id(6), null, "project.json")));

        assertThat(layout.files().get(id(2))).containsExactly("Art/logo.png");
        assertThat(layout.kept()).containsEntry(id(3), "Art/logo (2).png").containsEntry(id(4), "notes_.txt")
                .containsEntry(id(5), "a.b_c").containsEntry(id(6), "project (2).json");
        assertThat(layout.empty()).isEmpty();
    }

    @Test
    @DisplayName("keeps a kept file's extension only when it is short and plain")
    void readsKeptExtensions() {
        assertThat(ArchiveLayout.keptExtension("logo.png")).isEqualTo(".png");
        assertThat(ArchiveLayout.keptExtension("archive.tar.gz")).isEqualTo(".gz");
        assertThat(ArchiveLayout.keptExtension(".gitignore")).isEmpty();
        assertThat(ArchiveLayout.keptExtension("README")).isEmpty();
        assertThat(ArchiveLayout.keptExtension("a.")).isEmpty();
        assertThat(ArchiveLayout.keptExtension("a.abcdefghijklmnopq")).isEmpty();
    }

    /**
     * Returns a test id; ids sort by their number.
     *
     * @param number the number, below 16
     * @return the id
     */
    @NotNull
    private static UUID id(final int number) {
        return UUID.fromString("019a0000-0000-7000-8000-00000000000" + Integer.toHexString(number));
    }

    /**
     * Creates a folder to lay out.
     *
     * @param number the id's number
     * @param parent the parent's number, or {@code null} at the top
     * @param name   the name
     * @return the folder
     */
    @NotNull
    private static ArchiveLayout.Folder folder(final int number,
                                               @Nullable final Integer parent,
                                               @NotNull final String name) {
        return new ArchiveLayout.Folder(id(number), parent == null ? null : id(parent), name);
    }

    /**
     * Creates a document to lay out.
     *
     * @param number the id's number
     * @param folder the folder's number, or {@code null} at the top
     * @param name   the name
     * @param files  the paths its format wrote; one file stands for a one-file format, several for a directory
     *               format, none for no format
     * @return the document
     */
    @NotNull
    private static ArchiveLayout.Document document(final int number,
                                                   @Nullable final Integer folder,
                                                   @NotNull final String name,
                                                   @NotNull final String... files) {
        final ExportShape shape = files.length == 0 ? null
                : files.length == 1 ? ExportShape.file(files[0]) : ExportShape.directory();
        return new ArchiveLayout.Document(id(number), folder == null ? null : id(folder), name, shape,
                List.of(files));
    }

    /**
     * Creates a document at the top whose format declares a directory.
     *
     * @param number the id's number
     * @param name   the name
     * @param files  the paths its format wrote
     * @return the document
     */
    @NotNull
    private static ArchiveLayout.Document directory(final int number,
                                                    @NotNull final String name,
                                                    @NotNull final String... files) {
        return new ArchiveLayout.Document(id(number), null, name, ExportShape.directory(), List.of(files));
    }
}
