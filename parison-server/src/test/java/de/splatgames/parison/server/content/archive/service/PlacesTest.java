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

import de.splatgames.parison.module.api.format.FormatAssets;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.server.common.files.DataDirectory;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import de.splatgames.parison.server.platform.settings.service.FileLimits;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests where the files and documents of an import lie as formats see them: matching as the tree does, reserved
 * places and their bound, the read budget, and paths of the format's files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PlacesTest {

    /**
     * The data directory of a test.
     */
    @TempDir
    Path data;

    @Test
    @DisplayName("an import matches paths as the tree compares names and reserves each missing place once")
    void importMatchesAndReserves() throws IOException {
        final UUID forest = UUID.randomUUID();
        final ImportPlaces places = new ImportPlaces(Map.of("Tiles/Grass.png", this.upload(forest, "Grass.png",
                "abc")), Map.of("Tilesets/Forest.tsx", "tileset"), FileLimits.DEFAULTS);
        final Set<String> unresolved = new LinkedHashSet<>();
        final Set<String> named = new LinkedHashSet<>();
        final FormatContext context = places.context(ProjectDocuments.none(), "Maps", unresolved, named);

        assertThat(context.assets().byPath("../tiles/grass.PNG")).contains(AssetRef.of(forest));
        assertThat(context.assets().byPath("../../Tiles/Grass.png", "chunks/a.tmx")).contains(AssetRef.of(forest));
        assertThat(context.documents().byPath("../tilesets/forest.tsx")).contains("tileset");
        assertThat(context.documents().relativePath("tileset")).contains("../Tilesets/Forest.tsx");
        final Optional<AssetRef> missing = context.assets().byPath("../Art/hero.png");
        assertThat(missing).isPresent();
        assertThat(context.assets().byPath("../art/HERO.png")).isEqualTo(missing);
        assertThat(context.assets().relativePath(missing.orElseThrow())).contains("../Art/hero.png");
        assertThat(context.assets().info(missing.orElseThrow())).isEmpty();
        assertThat(places.pending()).containsOnlyKeys("Art/hero.png");
        assertThat(named).containsExactly("Tiles/Grass.png");
        assertThat(unresolved).containsExactly("Art/hero.png", "art/HERO.png");
        assertThatThrownBy(() -> context.assets().byPath("x.png", "../x.tmx"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("an import reserves no place the tree refuses and stops reserving at its bound")
    void boundsReservations() {
        final ImportPlaces places = new ImportPlaces(Map.of(), Map.of(), FileLimits.DEFAULTS);
        final FormatAssets assets = places.context(ProjectDocuments.none(), "", new LinkedHashSet<>(),
                new LinkedHashSet<>()).assets();

        assertThat(assets.byPath(" bad /x.png")).isEmpty();
        assertThat(assets.byPath("a/".repeat(13) + "deep.png")).isEmpty();
        assertThat(assets.byPath("x".repeat(201) + ".png")).isEmpty();
        for (int index = 0; index < ImportPlaces.MAX_PENDING; index++) {
            assertThat(assets.byPath("Art/" + index + ".png")).isPresent();
        }
        assertThat(assets.byPath("Art/one-more.png")).isEmpty();
        assertThat(assets.byPath("Art/7.png")).as("a place reserved before still answers").isPresent();
        assertThat(places.pending()).hasSize(ImportPlaces.MAX_PENDING);
    }

    @Test
    @DisplayName("all reads of an import, facts included, share one budget")
    void importBudget() throws IOException {
        final UUID file = UUID.randomUUID();
        final ImportPlaces places = new ImportPlaces(Map.of("a.bin", this.upload(file, "a.bin", "0123456789")),
                Map.of(), FileLimits.DEFAULTS, 25);
        final FormatAssets first = places.context(ProjectDocuments.none(), "", new LinkedHashSet<>(),
                new LinkedHashSet<>()).assets();
        final FormatAssets second = places.context(ProjectDocuments.none(), "", new LinkedHashSet<>(),
                new LinkedHashSet<>()).assets();

        try (InputStream input = first.open(AssetRef.of(file)).orElseThrow()) {
            assertThat(input.readAllBytes()).hasSize(10);
        }
        assertThat(first.info(AssetRef.of(file))).isPresent();
        try (InputStream input = second.open(AssetRef.of(file)).orElseThrow()) {
            assertThatThrownBy(input::readAllBytes).isInstanceOf(IOException.class);
        }
    }

    /**
     * Writes a file of an upload.
     *
     * @param id      the id it gets
     * @param name    its name
     * @param content its text
     * @return the file
     * @throws IOException if writing fails
     */
    @NotNull
    private ImportPlaces.Upload upload(@NotNull final UUID id,
                                       @NotNull final String name,
                                       @NotNull final String content) throws IOException {
        final TemporaryFile file = new TemporaryFiles(new DataDirectory(this.data.toString())).create();
        try (OutputStream output = file.output()) {
            output.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return new ImportPlaces.Upload(id, name, file);
    }
}
