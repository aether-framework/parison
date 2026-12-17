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
package de.splatgames.parison.glazz2d;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.glazz2d.cutscene.Glazz2dSceneFormat;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What the Glazz2D module adds to the Cutscenes module: the export of a scene as the engine plays it, which also
 * offers the engine's picture size of 480 by 270 pixels to the scene settings.
 *
 * <p>The Cutscenes module is an optional dependency: without it the Glazz2D module loads as before, and this class
 * is never loaded. The Cutscenes module knows nothing of Glazz2D; it lists the format among its exports because the
 * format is contributed.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.4.0
 * @see Glazz2dSceneFormat
 */
public final class Glazz2dOnCutscenes implements ModuleIntegration {

    /**
     * Creates the integration.
     */
    public Glazz2dOnCutscenes() {
        // Stateless.
    }

    /**
     * Contributes the Glazz2D scene format.
     *
     * @param spec the integration's declaration
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        Objects.requireNonNull(spec, "spec");
        spec.contribute(CutsceneApi.FORMATS, new Glazz2dSceneFormat());
    }

    /**
     * Names the integration.
     *
     * @return {@code Glazz2dOnCutscenes}
     */
    @NotNull
    @Override
    public String toString() {
        return "Glazz2dOnCutscenes";
    }
}
