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

import de.splatgames.parison.module.api.LocalizedText;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked declaration of frames: the screenshots, in order, that walk through a gesture, each with its caption.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name   the name, unique among the frames of the owner
 * @param frames the frames in order, {@value #MIN_FRAMES} to {@value #MAX_FRAMES}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FramesSpec
 */
public record FramesDefinition(@NotNull String name, @NotNull @Unmodifiable List<Frame> frames) {

    /**
     * The fewest frames a sequence has.
     */
    public static final int MIN_FRAMES = 2;

    /**
     * The most frames a sequence has.
     */
    public static final int MAX_FRAMES = 6;

    /**
     * The maximum number of characters of a caption and of each of its translations.
     */
    public static final int MAX_CAPTION_LENGTH = 60;

    /**
     * The most frame sequences an owner declares.
     */
    public static final int MAX_SEQUENCES = 16;

    /**
     * Validates the components and copies the frames.
     *
     * @throws NullPointerException if a component is {@code null} or {@code frames} contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FramesDefinition {
        Objects.requireNonNull(name, "name");
        frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
    }

    /**
     * One frame: a screenshot and the step it shows.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param screenshot the name of one of the owner's screenshots
     * @param caption    the step the frame shows, for example {@code Choose the object layer}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Frame(@NotNull String screenshot, @NotNull LocalizedText caption) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Frame {
            Objects.requireNonNull(screenshot, "screenshot");
            Objects.requireNonNull(caption, "caption");
        }
    }
}
