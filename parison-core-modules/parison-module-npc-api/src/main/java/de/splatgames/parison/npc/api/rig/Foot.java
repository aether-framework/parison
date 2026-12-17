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


package de.splatgames.parison.npc.api.rig;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Where a character stands in its frame: the foot point the game places on the character's position, and the box
 * around it that collides with the world.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param x      the foot point's column in the frame, in pixels from the left, at least 0
 * @param y      the foot point's row in the frame, in pixels from the top, at least 0
 * @param width  the width of the foot box, centered on the foot point, at least 1
 * @param height the height of the foot box, centered on the foot point, at least 1
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Foot(int x, int y, int width, int height) {

    /**
     * Validates the components.
     *
     * @throws IllegalArgumentException if the point is negative or the box is smaller than 1 by 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Foot {
        if (x < 0 || y < 0) {
            throw new IllegalArgumentException("A foot point is not left of or above its frame: " + x + ", " + y);
        }
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("A foot box is at least 1 by 1 pixels, not " + width + " by " + height);
        }
    }

    /**
     * Returns the foot of a frame of the given size: the middle of its bottom row with a box of one pixel.
     *
     * @param frameWidth  the width of the frame, at least 1
     * @param frameHeight the height of the frame, at least 1
     * @return the foot
     * @throws IllegalArgumentException if a size is below 1
     */
    @NotNull
    @Contract(pure = true)
    public static Foot bottomCenter(final int frameWidth, final int frameHeight) {
        if (frameWidth < 1 || frameHeight < 1) {
            throw new IllegalArgumentException("A frame is at least 1 by 1 pixels, not " + frameWidth + " by "
                    + frameHeight);
        }
        return new Foot(frameWidth / 2, frameHeight - 1, 1, 1);
    }
}
