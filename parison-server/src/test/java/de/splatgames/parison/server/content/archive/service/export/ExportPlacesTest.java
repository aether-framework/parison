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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.format.DocumentLinks;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests where the files and documents of an export lie as formats see them: matching paths by key, the reserved
 * places the export shows, and the read budget its formats share.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportPlacesTest {

    @Test
    @DisplayName("an export matches paths by key, shares one budget, and knows which reserved places it shows")
    void exportPlaces() throws IOException {
        final UUID file = UUID.randomUUID();
        final UUID reserved = UUID.randomUUID();
        final ExportPlaces places = new ExportPlaces(Map.of(), Map.of(file, "Tiles/Grass.png"),
                Map.of(reserved, "Art/hero.png"), Map.of("tileset", "Tilesets/Forest.tsx"), new Bytes(), 15);
        final FormatContext context = places.context(FormatContext.empty(), "Maps");
        final DocumentLinks links = context.documents();

        assertThat(context.assets().byPath("../tiles/grass.png")).contains(AssetRef.of(file));
        assertThat(context.assets().relativePath(AssetRef.of(reserved), "deep/x.tmx")).contains("../../Art/hero.png");
        assertThat(links.byPath("../TILESETS/forest.tsx")).contains("tileset");
        assertThat(places.reserves(reserved)).isTrue();
        assertThat(places.reserves(file)).isFalse();
        assertThatThrownBy(() -> links.relativePath("tileset", "a//b")).isInstanceOf(IllegalArgumentException.class);
        final Bounded budget = new Bounded(places);
        assertThat(budget.read(10)).isEqualTo(10);
        assertThatThrownBy(() -> budget.read(10)).isInstanceOf(IOException.class);
    }

    /**
     * Spends an export's budget the way its streams do.
     *
     * @param places the export
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Bounded(@NotNull ExportPlaces places) {

        /**
         * Reads bytes against the budget.
         *
         * @param bytes how many
         * @return how many were spent
         * @throws IOException if the budget is spent
         */
        int read(final int bytes) throws IOException {
            this.places.spend(bytes);
            return bytes;
        }
    }

    /**
     * Revisions that hold nothing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Bytes implements ExportPlaces.Revisions {

        /**
         * Finds no revision.
         *
         * @param fileId the file
         * @param number the revision's number
         * @return empty
         */
        @NotNull
        @Override
        public Optional<AssetStore.Revision> revision(@NotNull final UUID fileId, final int number) {
            return Optional.empty();
        }

        /**
         * Opens nothing.
         *
         * @param revision the revision
         * @return an empty stream
         */
        @NotNull
        @Override
        public InputStream open(@NotNull final AssetStore.Revision revision) {
            return new ByteArrayInputStream(new byte[0]);
        }
    }
}
