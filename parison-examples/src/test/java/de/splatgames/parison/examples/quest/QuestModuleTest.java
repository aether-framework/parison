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

package de.splatgames.parison.examples.quest;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.definition.ModuleDefinitionExamples;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the example module the way a module's own test checks its declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuestModuleTest {

    @Test
    @DisplayName("the example declaration is valid and produces the expected manifest")
    void declarationIsValid() {
        final ModuleDefinition definition = ModuleDefinitionExamples.checkModuleDefinition();

        assertThat(ModuleManifest.of(definition, QuestModule.class).toJson()).isEqualTo("""
                {
                  "formatVersion" : 1,
                  "id" : "acme.quests",
                  "version" : "1.0.0",
                  "displayName" : "Quests",
                  "icon" : "scroll-text",
                  "requiresHost" : "^0.1",
                  "dependencies" : [ ],
                  "documents" : [ {
                    "name" : "log",
                    "dataVersion" : 1,
                    "formats" : [ ]
                  } ],
                  "entryPoint" : "de.splatgames.parison.examples.quest.QuestModule"
                }
                """);
        assertThat(definition.document(QuestModule.LOG).orElseThrow().newContent()).isEqualTo(QuestLog.empty());
    }

    @Test
    @DisplayName("the icon example declares a valid icon")
    void iconExampleIsValid() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(ModuleId.of("acme.dialogue")).version("1.0.0").requiresHost("^0.1");
            ModuleDefinitionExamples.declareModuleIcon(module);
        });

        assertThat(definition.displayName()).isEqualTo("Dialogue");
        assertThat(definition.icon()).contains("message-square");
        assertThat(ModuleManifest.of(definition, QuestModule.class).toJson())
                .contains("\"icon\" : \"message-square\"");
    }

    @Test
    @DisplayName("the dependency reason example declares a reason with its translations")
    void dependencyReasonExampleIsValid() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(ModuleId.of("acme.dialogue")).version("1.0.0").requiresHost("^0.1").displayName("Dialogue");
            ModuleDefinitionExamples.declareDependencyReason(module);
        });

        assertThat(definition.dependencyReason(ModuleId.of("core.world"))).hasValueSatisfying(reason -> {
            assertThat(reason.text()).isEqualTo("for its calendar and clock");
            assertThat(reason.in("de")).isEqualTo("für Kalender und Uhr");
            assertThat(reason.in("ja")).isEqualTo("暦と時計のため");
        });
    }
}
