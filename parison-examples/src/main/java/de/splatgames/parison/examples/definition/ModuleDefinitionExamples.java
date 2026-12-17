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

import static de.splatgames.parison.examples.quest.QuestModule.LOG;

import de.splatgames.parison.examples.quest.QuestModule;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for {@link ModuleDefinition} and {@link ModuleSpec}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleDefinitionExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private ModuleDefinitionExamples() {
    }

    /**
     * Checks the declaration of the example module, as a module's own test would.
     *
     * @return the checked definition
     */
    @NotNull
    public static ModuleDefinition checkModuleDefinition() {
        // @start region="checkModuleDefinition"
        final ModuleDefinition definition = ModuleDefinition.of(new QuestModule());
        // @end
        return definition;
    }

    /**
     * Declares the display name of a dialogue module together with its icon.
     *
     * @param module the specification to declare into
     */
    public static void declareModuleIcon(@NotNull final ModuleSpec module) {
        // @start region="declareModuleIcon"
        module.displayName("Dialogue")
                .icon("message-square");
        // @end
    }

    /**
     * Declares a dependency together with what the module uses it for, in several languages.
     *
     * @param module the specification to declare into
     */
    public static void declareDependencyReason(@NotNull final ModuleSpec module) {
        // @start region="declareDependencyReason"
        final ModuleId world = ModuleId.of("core.world");
        module.dependsOn(world, "^0.1")
                .dependencyReason(world, "for its calendar and clock")
                .dependencyReason(world, "de", "für Kalender und Uhr")
                .dependencyReason(world, "ja", "暦と時計のため");
        // @end
    }

    /**
     * Declares a module's name and description in several languages.
     *
     * @param module the specification to declare into
     */
    public static void declareLocalizedNames(@NotNull final ModuleSpec module) {
        // @start region="declareLocalizedNames"
        module.displayName("Dialogue")
                .displayName("de", "Dialoge")
                .displayName("ja", "会話")
                .description("Branching conversations for characters")
                .description("de", "Verzweigte Gespräche für Figuren");
        // @end
    }

    /**
     * Declares the name and description of a document type in several languages.
     *
     * @param module the specification to declare into
     */
    public static void declareDocumentNames(@NotNull final ModuleSpec module) {
        // @start region="declareDocumentNames"
        module.document(LOG)
                .displayName("Quest log")
                .displayName("de", "Questbuch")
                .description("All quests of the game with their steps");
        // @end
    }

    /**
     * Looks up a localized text for a user whose language has no entry of its own.
     *
     * @return the German text, found through the language of {@code de-AT}
     */
    @NotNull
    public static String localizedText() {
        // @start region="localizedText"
        final LocalizedText name = LocalizedText.of("Dialogue", Map.of("de", "Dialoge", "ja", "会話"));
        final String forAustrians = name.in("de-AT");
        // @end
        return forAustrians;
    }
}
