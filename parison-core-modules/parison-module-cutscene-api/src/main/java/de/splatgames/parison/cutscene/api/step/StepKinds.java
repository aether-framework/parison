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

package de.splatgames.parison.cutscene.api.step;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The kinds of steps the scenes of a project can have: those Parison brings, and those of the modules that are enabled
 * in the project.
 *
 * <p>A module asks for it with {@link CutsceneApi#KINDS} where it has no extensions of its own to look through, such
 * as in an action:
 * {@snippet lang=java :
 * List<StepKind> kinds = call.services().find(CutsceneApi.KINDS).map(StepKinds::all).orElse(List.of());
 * }
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface StepKinds {

    /**
     * Returns the kinds.
     *
     * @return the kinds, those Parison brings first, each type once
     */
    @NotNull
    @Unmodifiable
    List<StepKind> all();
}
