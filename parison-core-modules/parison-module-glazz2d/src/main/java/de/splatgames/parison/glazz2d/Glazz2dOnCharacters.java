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

import de.splatgames.parison.glazz2d.font.check.BoxFitCheck;
import de.splatgames.parison.glazz2d.npc.aspect.EngineAspect;
import de.splatgames.parison.glazz2d.npc.check.RigFitCheck;
import de.splatgames.parison.glazz2d.npc.export.Glazz2dCharacterFormat;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.npc.api.NpcApi;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What the Glazz2D module adds to the Characters module: the engine aspect of a character (walk and run speed, foot
 * box, emote offset), the check that the rigs of characters and archetypes fit the engine, the check that a
 * character's name and description fit the game's dialog box in every language, and the export of a character as the
 * folder the engine loads.
 *
 * <p>The Characters module is an optional dependency: without it the Glazz2D module loads as before, and this class
 * is never loaded. Without the Glazz2D module, the Characters module keeps a character's engine aspect unchanged.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see EngineAspect
 * @see RigFitCheck
 * @see BoxFitCheck
 * @see Glazz2dCharacterFormat
 */
public final class Glazz2dOnCharacters implements ModuleIntegration {

    /**
     * Creates the integration.
     */
    public Glazz2dOnCharacters() {
        // Stateless.
    }

    /**
     * Contributes the engine aspect, the rig check, the check that texts fit the dialog box and, where the Characters
     * module offers the character export view, the Glazz2D export.
     *
     * @param spec the integration's declaration
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        Objects.requireNonNull(spec, "spec");
        spec.contribute(NpcApi.ASPECTS, EngineAspect.ASPECT);
        spec.contribute(NpcApi.CHECKS, new RigFitCheck());
        spec.contribute(NpcApi.CHECKS, BoxFitCheck.inProject());
        if (Glazz2dOnCharacters.exportsCharacters(spec.target())) {
            spec.contributeViewFormat(NpcApi.EXPORT_VIEW, "^1", new Glazz2dCharacterFormat());
        }
    }

    /**
     * Tells whether the Characters module offers the character export view; a module that does not offers no place
     * for the Glazz2D export, which is then left out instead of being refused.
     *
     * @param target the Characters module as it is installed
     * @return whether one of its document types declares the character export view
     */
    private static boolean exportsCharacters(@NotNull final ModulePresence target) {
        return target.documents().stream()
                .flatMap(document -> document.views().stream())
                .anyMatch(view -> view.ref().equals(NpcApi.EXPORT_VIEW));
    }

    /**
     * Names the integration.
     *
     * @return {@code Glazz2dOnCharacters}
     */
    @NotNull
    @Override
    public String toString() {
        return "Glazz2dOnCharacters";
    }
}
