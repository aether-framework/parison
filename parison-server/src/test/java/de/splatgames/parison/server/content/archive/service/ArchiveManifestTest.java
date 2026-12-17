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

import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Checks how {@code project.json} lists the formats of a document: one format as before, several with each one's
 * files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArchiveManifestTest {

    @Test
    @DisplayName("a document in one format writes no formats list, and one without it reads back as before")
    void keepsTheOneFormatShape() {
        final ArchiveManifest manifest = manifest(new ArchiveManifest.Document("d1", "core.translation", "table",
                "Signs", Optional.empty(), 2, Optional.of("csv"), List.of("Signs.csv")));

        final JsonNode json = ArchiveManifest.CODEC.encodeStart(JsonNodeOps.INSTANCE, manifest)
                .getOrThrow(IllegalStateException::new);
        final ArchiveManifest read = ArchiveManifest.CODEC.parse(JsonNodeOps.INSTANCE, json)
                .getOrThrow(IllegalStateException::new);

        assertThat(json.get("documents").get(0).has("formats")).isFalse();
        assertThat(read.documents().getFirst().formats()).isEmpty();
        assertThat(read.documents().getFirst().files()).containsExactly("Signs.csv");
    }

    @Test
    @DisplayName("a document in several formats lists each format with its files, and reads back the same")
    void listsSeveralFormats() {
        final ArchiveManifest.Document document = new ArchiveManifest.Document("d1", "core.translation", "table",
                "Signs", Optional.empty(), 2, Optional.of("csv"), List.of("Signs.csv", "Signs.tsv"),
                Optional.of(List.of(new ArchiveManifest.FormatFiles("csv", List.of("Signs.csv")),
                        new ArchiveManifest.FormatFiles("tsv", List.of("Signs.tsv")))));

        final JsonNode json = ArchiveManifest.CODEC.encodeStart(JsonNodeOps.INSTANCE, manifest(document))
                .getOrThrow(IllegalStateException::new);

        assertThat(json.get("documents").get(0).get("formats").toString()).isEqualTo("[{\"name\":\"csv\",\"files\":"
                + "[\"Signs.csv\"]},{\"name\":\"tsv\",\"files\":[\"Signs.tsv\"]}]");
        assertThat(ArchiveManifest.CODEC.parse(JsonNodeOps.INSTANCE, json).getOrThrow(IllegalStateException::new)
                .documents())
                .containsExactly(document);
    }

    /**
     * Builds a manifest with one document.
     *
     * @param document the document
     * @return the manifest
     */
    @NotNull
    private static ArchiveManifest manifest(@NotNull final ArchiveManifest.Document document) {
        return new ArchiveManifest(ArchiveManifest.FORMAT_VERSION, "0.1.0", "Starely", Optional.empty(), false,
                List.of(new ArchiveManifest.Module("core.translation", "0.2.0")), List.of(), List.of(document),
                List.of(), List.of());
    }
}
