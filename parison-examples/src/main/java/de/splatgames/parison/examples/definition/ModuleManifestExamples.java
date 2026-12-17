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

import de.splatgames.parison.examples.quest.QuestModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for {@link ModuleManifest}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleManifestExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private ModuleManifestExamples() {
    }

    /**
     * Checks a manifest read from the example module's jar against the module's declaration, as a server does before
     * it loads the module.
     *
     * @param definition the checked declaration of {@link QuestModule}
     * @param manifest   the manifest read from the jar, with or without UI
     * @return {@code true} if the manifest describes the declaration
     */
    public static boolean compareManifestWithDeclaration(@NotNull final ModuleDefinition definition,
                                                         @NotNull final ModuleManifest manifest) {
        // @start region="compareManifestWithDeclaration"
        final ModuleManifest declared = ModuleManifest.of(definition, QuestModule.class);
        final boolean matches = declared.equals(manifest.withUi(Optional.empty()));
        // @end
        return matches;
    }
}
