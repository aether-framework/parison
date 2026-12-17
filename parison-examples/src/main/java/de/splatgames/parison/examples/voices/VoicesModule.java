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

package de.splatgames.parison.examples.voices;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import org.jetbrains.annotations.NotNull;

/**
 * An example module of voice recordings that adds the file of each line's recording to the CSV export of the
 * Translation module when Translation is installed, and works alone when it is not.
 *
 * <p>The module class never refers to Translation's API: it names Translation by its id text and creates the
 * integration with a lambda, so it loads without Translation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class VoicesModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.voices");

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public VoicesModule() {
    }

    /**
     * Declares the module with its optional dependency on Translation and the integration with it.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Voices");
        // @start region="declareTranslationIntegration"
        final ModuleId translation = ModuleId.of("core.translation");
        module.optionalDependency(translation, "^0.2.3")
                .integration(translation, () -> new VoicesTranslation());
        // @end
    }
}
