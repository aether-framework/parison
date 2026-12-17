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

package de.splatgames.parison.translation.contributor;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import org.jetbrains.annotations.NotNull;

/**
 * A fake second module for the tests, {@code acme.voices}, that adds a voice file column to Translation's CSV export
 * through an optional integration, written the way a real contributor writes it.
 *
 * <p>Its module class never touches Translation's API: Translation is named by its id text and the integration is
 * created by a lambda.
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
     * Creates the module.
     */
    public VoicesModule() {
        // Stateless.
    }

    /**
     * Declares the module, its optional dependency on Translation and the integration with it.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Voices");
        final ModuleId translation = ModuleId.of("core.translation");
        module.optionalDependency(translation, "^0.1.0")
                .integration(translation, () -> new VoicesTranslation());
    }
}
