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

package de.splatgames.parison.examples.cutscene;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import org.jetbrains.annotations.NotNull;

/**
 * An example module that works without Cutscenes, and adds a step to it where it is installed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AcmeTown implements ParisonModule {

    /**
     * The module id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.town");

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public AcmeTown() {
    }

    /**
     * Declares the module and what it contributes if Cutscenes is there.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Acme town");
        // @start region="optionalScenes"
        final ModuleId cutscenes = ModuleId.of("core.cutscene"); // CutsceneApi may be missing here
        module.optionalDependency(cutscenes, "^0.1")
                .integration(cutscenes, () -> scenes -> scenes
                        .contribute(CutsceneApi.STEP_KINDS, RingBell.kind()));
        // @end
    }
}
