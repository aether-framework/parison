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

package de.splatgames.parison.module.api.media;

import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of frames: the screenshots, in order, that walk through a gesture step by step.
 *
 * <p>Frames have {@value FramesDefinition#MIN_FRAMES} to {@value FramesDefinition#MAX_FRAMES} frames, each declared
 * with {@link #frame(String)} and a caption, and each naming a different screenshot of the owner. Frames whose
 * screenshot is left out, or whose screenshot files fail their check, are left out as a whole.
 *
 * <p>Instances are confined to the thread that runs the declaration; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseNotesSpec#frames(String)
 * @see FramesDefinition
 */
@ApiStatus.NonExtendable
public interface FramesSpec {

    /**
     * Declares the next frame.
     *
     * @param screenshot the name of a screenshot declared with {@link ReleaseNotesSpec#screenshot(String)}
     * @return the specification of the frame, to declare its caption
     * @throws NullPointerException if {@code screenshot} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    FrameSpec frame(@NotNull final String screenshot);
}
