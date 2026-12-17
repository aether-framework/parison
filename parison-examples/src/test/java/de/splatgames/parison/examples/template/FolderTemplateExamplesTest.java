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

package de.splatgames.parison.examples.template;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.tilemap.TilemapModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.template.FolderTemplate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the examples for folder templates.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FolderTemplateExamplesTest {

    @Test
    @DisplayName("the map editor ships its template by region, and the file passes the check")
    void shipsATemplate() {
        final Map<String, FolderTemplate> templates = FolderTemplateExamples.testFolderTemplates();

        assertThat(ModuleDefinition.of(new TilemapModule()).folderTemplates()).containsExactly("by-region");
        final FolderTemplate template = templates.get("by-region");
        assertThat(template.name().in("de")).isEqualTo("Nach Regionen");
        assertThat(template.folderCount()).isEqualTo(4);
        assertThat(template.folders().getFirst().folders()).extracting(folder -> folder.name().in("ja"))
                .containsExactly("港", "森");
        assertThat(template.suggestedModules()).containsExactly(ModuleId.of("acme.cartography"));
    }

    @Test
    @DisplayName("reading a small template counts its folders at every level")
    void readsATemplate() {
        assertThat(FolderTemplateExamples.readFolderTemplate()).isEqualTo(3);
    }
}
