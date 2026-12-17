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

package de.splatgames.parison.examples.definition;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.quest.QuestModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the manifest examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleManifestExamplesTest {

    @Test
    @DisplayName("a manifest with a UI matches the declaration it was written from, a changed one does not")
    void comparesWithoutUi() {
        final ModuleDefinition definition = ModuleDefinitionExamples.checkModuleDefinition();
        final ModuleManifest declared = ModuleManifest.of(definition, QuestModule.class);
        final TreeMap<String, String> files = new TreeMap<>();
        files.put("entry-3f2a1b9c.js", "sha256-nwhbEHmrOPd2u7OTDf0GeoOMo+BIOv+GJfiIN+jtlkw=");
        final TreeMap<String, Integer> documents = new TreeMap<>();
        documents.put("log", 1);
        final ModuleManifest withUi = declared.withUi(Optional.of(new ModuleManifest.Ui("entry-3f2a1b9c.js",
                List.of(), files, SemanticVersion.parse("0.1.0"), SemanticVersion.parse("19.3.1"),
                SemanticVersion.parse("1.8.1"), SemanticVersion.parse("4.3.5"), documents)));
        final ModuleManifest otherVersion = new ModuleManifest(declared.formatVersion(), declared.id(),
                SemanticVersion.parse("2.0.0"), declared.displayName(), declared.icon(), declared.requiresHost(),
                declared.dependencies(), declared.documents(), declared.entryPoint());

        assertThat(ModuleManifestExamples.compareManifestWithDeclaration(definition, declared)).isTrue();
        assertThat(ModuleManifestExamples.compareManifestWithDeclaration(definition, withUi)).isTrue();
        assertThat(ModuleManifestExamples.compareManifestWithDeclaration(definition, otherVersion)).isFalse();
    }
}
