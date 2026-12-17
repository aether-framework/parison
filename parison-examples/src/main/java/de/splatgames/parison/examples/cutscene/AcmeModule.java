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
 * An example module that adds the steps {@link GiveItem} and {@link CoinToss} to cutscenes, and the export
 * {@link AcmeSceneFormat}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AcmeModule implements ParisonModule {

    /**
     * The module id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.scenes");

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public AcmeModule() {
    }

    /**
     * Declares the module and what it contributes to Cutscenes.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Acme scenes");
        // @start region="acmeScenes"
        module.dependsOn(CutsceneApi.ID, "^0.1")
                .integration(CutsceneApi.ID, () -> scenes -> scenes
                        .contribute(CutsceneApi.STEP_KINDS, GiveItem.kind())
                        .contribute(CutsceneApi.STEP_KINDS, CoinToss.kind())
                        .contribute(CutsceneApi.FORMATS, new AcmeSceneFormat()));
        // @end
    }
}
