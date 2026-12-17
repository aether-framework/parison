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

import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one frame of a sequence: its caption, which says the step the frame shows.
 *
 * <p>The caption is required, exactly once, at most {@value FramesDefinition#MAX_CAPTION_LENGTH} characters without a
 * line break, such as {@code Choose the object layer}; translations follow the rules of
 * {@link ModuleSpec#displayName(String, String)}.
 *
 * <p>Instances are confined to the thread that runs the declaration; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FramesSpec
 */
@ApiStatus.NonExtendable
public interface FrameSpec {

    /**
     * Declares the caption of the frame.
     *
     * @param caption the caption in the owner's own language
     * @return this specification
     * @throws NullPointerException if {@code caption} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    FrameSpec caption(@NotNull final String caption);

    /**
     * Declares the caption in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param caption     the caption in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    FrameSpec caption(@NotNull final String languageTag, @NotNull final String caption);

    /**
     * Returns to the frames, to declare the next frame.
     *
     * @return the specification of the frames
     */
    @NotNull
    FramesSpec and();
}
