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

package de.splatgames.parison.cutscene.api.export;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Finds what the ids in a scene are called in the export.
 *
 * <p>Parison implements it. An export asks its steps ({@link ExportedStep}) and needs this only for the scene as a
 * whole, such as the place that starts it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.OverrideOnly
public interface SceneNames {

    /**
     * Returns where a spot lies.
     *
     * @param spot the spot
     * @return the place on the map; empty if it depends on where somebody stands or the place is gone
     */
    @NotNull
    Optional<ExportedSpot> spot(@NotNull final Spot spot);

    /**
     * Returns somebody of the cast.
     *
     * @param id the id in the cast
     * @return the cast member, or empty if nobody has the id
     */
    @NotNull
    Optional<ExportedCastMember> member(@NotNull final String id);

    /**
     * Returns a text of a step.
     *
     * @param step the id of the step
     * @param slot the name of the text in the step
     * @return the text; its key is there even if nobody wrote the words yet
     */
    @NotNull
    ExportedText text(@NotNull final String step, @NotNull final String slot);

    /**
     * Returns what a flag is called.
     *
     * @param flag the flag
     * @return the key
     */
    @NotNull
    String key(@NotNull final FlagRef flag);

    /**
     * Returns what a variable is called.
     *
     * @param variable the variable
     * @return the key
     */
    @NotNull
    String key(@NotNull final VariableRef variable);
}
