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

package de.splatgames.parison.examples.dialogue;

import de.splatgames.parison.examples.definition.LanguageExamples;
import de.splatgames.parison.examples.release.IllustrationExamples;
import de.splatgames.parison.examples.release.ReleaseExamples;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import org.jetbrains.annotations.NotNull;

/**
 * An example dialogue module whose conversations are voiced in the project's languages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogueModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.screenplay");

    /**
     * The conversation document type.
     */
    public static final DocumentType<Conversation> CONVERSATION = DocumentType.of(ID, "conversation",
            Conversation.class);

    /**
     * Creates the module.
     */
    public DialogueModule() {
    }

    /**
     * Declares the module and its conversation.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Dialogue");
        LanguageExamples.declareLanguages(module);
        IllustrationExamples.declareSourceActivity(module);
        ReleaseExamples.declareActionNeeded(module);
        ReleaseExamples.declareParisonPlaces(module);
    }
}
