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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.dynamic.TaggedDynamic;
import de.splatgames.aether.datafixers.core.AetherDataFixer;
import de.splatgames.aether.datafixers.core.bootstrap.DataFixerRuntimeFactory;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Upgrades version 1 manifests through Aether Datafixers and checks what version 2 makes of them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArchiveManifestDataTest {

    /**
     * Parses JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A version 1 manifest as Parison wrote it before folders: a module with one type and a module with two.
     */
    private static final String VERSION_ONE = """
            {"formatVersion": 1, "parisonVersion": "0.1.0", "projectName": "Starely",
             "modules": [{"id": "core.translation", "version": "0.2.0"}, {"id": "acme.atlas", "version": "1.0.0"}],
             "documents": [
               {"id": "019a0000-0000-7000-8000-000000000001", "module": "core.translation", "type": "table",
                "name": "Main", "dataVersion": 2, "format": "csv",
                "files": ["core.translation/table/main/translations.csv"]},
               {"id": "019a0000-0000-7000-8000-000000000002", "module": "acme.atlas", "type": "map",
                "name": "Main", "dataVersion": 1, "files": []},
               {"id": "019a0000-0000-7000-8000-000000000003", "module": "acme.atlas", "type": "tileset",
                "name": "Main", "dataVersion": 1, "files": []},
               {"id": "019a0000-0000-7000-8000-000000000004", "module": "core.translation", "type": "table",
                "name": "Second", "dataVersion": 2, "files": []}]}
            """;

    @Test
    @DisplayName("puts each document into a folder per module, and a subfolder per type for modules with several")
    void arrangesByModuleAndType() {
        final ArchiveManifest manifest = upgrade(VERSION_ONE);

        assertThat(manifest.formatVersion()).isEqualTo(2);
        assertThat(manifest.pathLimitsLifted()).isFalse();
        assertThat(manifest.folders()).extracting(ArchiveManifest.Folder::name)
                .containsExactly("Translation", "Atlas", "Maps", "Tilesets");
        assertThat(manifest.folders()).extracting(ArchiveManifest.Folder::path)
                .containsExactly("Translation", "Atlas", "Atlas/Maps", "Atlas/Tilesets");
        final ArchiveManifest.Folder translation = manifest.folders().get(0);
        final ArchiveManifest.Folder atlas = manifest.folders().get(1);
        assertThat(translation.parent()).isEmpty();
        assertThat(manifest.folders().get(2).parent()).contains(atlas.id());
        assertThat(manifest.documents()).extracting(document -> document.folder().orElseThrow()).containsExactly(
                translation.id(), manifest.folders().get(2).id(), manifest.folders().get(3).id(), translation.id());
        assertThat(manifest.documents().get(0).files()).as("the document stays as it was")
                .containsExactly("core.translation/table/main/translations.csv");
        assertThat(manifest.documents().get(0).id()).isEqualTo("019a0000-0000-7000-8000-000000000001");
    }

    @Test
    @DisplayName("invents folder ids that are the same every time and that an import never keeps")
    void inventsStableIds() {
        final ArchiveManifest first = upgrade(VERSION_ONE);
        final ArchiveManifest second = upgrade(VERSION_ONE);

        assertThat(first.folders()).isEqualTo(second.folders());
        assertThat(first.folders()).allSatisfy(folder -> assertThat(folder.id().charAt(14)).isEqualTo('3'));
    }

    @Test
    @DisplayName("upgrades a manifest without documents to an empty tree")
    void upgradesEmptyProjects() {
        final ArchiveManifest manifest = upgrade("{\"formatVersion\":1,\"parisonVersion\":\"0.1.0\","
                + "\"projectName\":\"Empty\",\"modules\":[],\"documents\":[]}");

        assertThat(manifest.folders()).isEmpty();
        assertThat(manifest.documents()).isEmpty();
    }

    @Test
    @DisplayName("turns the kept files of a version 2 manifest into files without hashes or pins")
    void keptFilesBecomeFiles() {
        final AetherDataFixer fixer = new DataFixerRuntimeFactory().create(ArchiveManifestData.FILES,
                new ArchiveManifestData(new Fixed()));
        final TaggedDynamic upgraded = fixer.update(new TaggedDynamic(ArchiveManifest.TYPE, new Dynamic<>(
                JsonNodeOps.INSTANCE, MAPPER.readTree("""
                        {"formatVersion": 2, "parisonVersion": "0.1.0", "projectName": "Kept",
                         "pathLimitsLifted": false, "modules": [], "folders": [], "documents": [],
                         "keptFiles": [{"id": "019a0000-0000-7000-8000-00000000a001", "name": "logo.png",
                                        "path": "logo.png"}]}
                        """))), ArchiveManifestData.TREE, ArchiveManifestData.FILES);
        final ArchiveManifest manifest = ArchiveManifest.CODEC.parse(JsonNodeOps.INSTANCE,
                (JsonNode) upgraded.value().value()).getOrThrow(IllegalStateException::new);

        assertThat(manifest.formatVersion()).isEqualTo(3);
        assertThat(manifest.files()).containsExactly(new ArchiveManifest.File("019a0000-0000-7000-8000-00000000a001",
                "logo.png", Optional.empty(), "logo.png"));
        assertThat(manifest.pending()).isEmpty();
    }

    @Test
    @DisplayName("brings a version 1 manifest through both fixes to version 3")
    void upgradesFromTheFirstVersion() {
        final AetherDataFixer fixer = new DataFixerRuntimeFactory().create(ArchiveManifestData.FILES,
                new ArchiveManifestData(new Fixed()));
        final TaggedDynamic upgraded = fixer.update(new TaggedDynamic(ArchiveManifest.TYPE,
                new Dynamic<>(JsonNodeOps.INSTANCE, MAPPER.readTree(VERSION_ONE))), ArchiveManifestData.BY_TYPE,
                ArchiveManifestData.FILES);
        final ArchiveManifest manifest = ArchiveManifest.CODEC.parse(JsonNodeOps.INSTANCE,
                (JsonNode) upgraded.value().value()).getOrThrow(IllegalStateException::new);

        assertThat(manifest.formatVersion()).isEqualTo(3);
        assertThat(manifest.folders()).extracting(ArchiveManifest.Folder::path)
                .containsExactly("Translation", "Atlas", "Atlas/Maps", "Atlas/Tilesets");
        assertThat(manifest.documents()).hasSize(4);
        assertThat(manifest.files()).isEmpty();
        assertThat(manifest.pending()).isEmpty();
    }

    /**
     * Upgrades a version 1 manifest with a fixed arrangement and decodes it.
     *
     * @param json the manifest
     * @return the decoded version 2 manifest
     */
    @NotNull
    private static ArchiveManifest upgrade(@NotNull final String json) {
        final AetherDataFixer fixer = new DataFixerRuntimeFactory().create(ArchiveManifestData.TREE,
                new ArchiveManifestData(new Fixed()));
        final TaggedDynamic upgraded = fixer.update(new TaggedDynamic(ArchiveManifest.TYPE,
                new Dynamic<>(JsonNodeOps.INSTANCE, MAPPER.readTree(json))), ArchiveManifestData.BY_TYPE,
                new DataVersion(2));
        return ArchiveManifest.CODEC.parse(JsonNodeOps.INSTANCE, (JsonNode) upgraded.value().value())
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Names the folders as the installed Translation module and a two-type Atlas module would.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Fixed implements ArchiveManifestData.Arrangement {

        /**
         * Returns the module's display name.
         *
         * @param module the module id
         * @return its display name
         */
        @NotNull
        @Override
        public String moduleFolder(@NotNull final String module) {
            return module.equals("core.translation") ? "Translation" : "Atlas";
        }

        /**
         * Returns the type's display name for the two-type module.
         *
         * @param module the module id
         * @param type   the type name
         * @return the name, empty for the one-type module
         */
        @NotNull
        @Override
        public Optional<String> typeFolder(@NotNull final String module, @NotNull final String type) {
            return module.equals("acme.atlas") ? Optional.of(type.equals("map") ? "Maps" : "Tilesets")
                    : Optional.empty();
        }
    }
}
