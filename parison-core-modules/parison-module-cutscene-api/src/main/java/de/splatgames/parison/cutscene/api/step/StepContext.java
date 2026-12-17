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

import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.world.api.extension.TermContext;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * What a step may ask when it says what it changes: who is there, where they stand, and how the world is, all at the
 * moment the step starts.
 *
 * <p>Parison notes what a step asks, so that it can tell people what a scene depends on. A step therefore asks only
 * here and never anywhere else; for the same questions it always gives the same answer.
 *
 * <p>Belongs to the call it was given to and to its thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface StepContext {

    /**
     * Returns somebody of the cast.
     *
     * @param who the id
     * @return the cast member, or empty if nobody has the id
     * @throws NullPointerException if {@code who} is {@code null}
     */
    @NotNull
    Optional<CastMember> member(@NotNull final String who);

    /**
     * Returns where somebody stands.
     *
     * @param who the id of the cast member
     * @return the spot, or empty if they are not there or nobody knows where they are
     * @throws NullPointerException if {@code who} is {@code null}
     */
    @NotNull
    Optional<Spot> spot(@NotNull final String who);

    /**
     * Returns the world.
     *
     * @return flags, variables, facts, the time and the place, with "not known" where nobody knows
     */
    @NotNull
    TermContext world();
}
