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

import de.splatgames.parison.npc.api.internal.Checks;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * An animation of a rig, such as walking: a run of frames per direction on the sheet.
 *
 * <p>The frames of direction {@code d} (its position in {@link #directions()}) start at frame
 * {@code first + d * frames}; frame {@code n} of a sheet sits in column {@code n % columns} and row
 * {@code n / columns}, where {@code columns} is the rig's.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key        the key the game reads, a lower-case letter followed by lower-case letters, digits and
 *                   underscores
 * @param name       the name people read; not blank
 * @param first      the frame number of the first frame of the first direction, at least 0; the animation ends
 *                   at frame {@value #MAX_FRAMES} at the latest
 * @param frames     the number of frames per direction, at least 1
 * @param durations  how long each frame shows, in milliseconds, one per frame, each at least 1
 * @param directions the keys of the rig's directions the animation has, in sheet order; at least one, distinct
 * @param loop       whether the animation starts over after its last frame
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Animation(@NotNull String key,
                        @NotNull String name,
                        int first,
                        int frames,
                        @NotNull @Unmodifiable List<Integer> durations,
                        @NotNull @Unmodifiable List<String> directions,
                        boolean loop) {

    /**
     * The frame number no animation reaches: a sheet holds at most this many frames.
     */
    public static final int MAX_FRAMES = 65_536;

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if the key is not valid, the name is blank, {@code first} is negative,
     *                                  {@code frames} is below 1, it ends past {@link #MAX_FRAMES}, the durations do
     *                                  not match the frames or one is below 1, or the directions are empty, not
     *                                  valid keys or not distinct
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Animation {
        Checks.key(key, "an animation");
        Checks.name(name, "An animation");
        if (first < 0 || frames < 1) {
            throw new IllegalArgumentException("An animation starts at frame 0 or later and has at least one frame,"
                    + " not " + first + " and " + frames);
        }
        durations = List.copyOf(durations);
        directions = List.copyOf(directions);
        if (durations.size() != frames) {
            throw new IllegalArgumentException("An animation has one duration per frame: " + frames + " frames, "
                    + durations.size() + " durations");
        }
        for (final Integer duration : durations) {
            if (Objects.requireNonNull(duration, "duration") < 1) {
                throw new IllegalArgumentException("A frame shows at least 1 millisecond, not " + duration);
            }
        }
        if (directions.isEmpty()) {
            throw new IllegalArgumentException("An animation faces at least one direction");
        }
        directions.forEach(direction -> Checks.key(direction, "a direction"));
        Checks.distinct(directions, direction -> direction, "directions");
        if (first + (long) directions.size() * frames > MAX_FRAMES) {
            throw new IllegalArgumentException("An animation ends at frame " + MAX_FRAMES + " at the latest");
        }
    }

    /**
     * Returns the frame number after the animation's last frame.
     *
     * @return {@code first + directions * frames}
     */
    public long end() {
        return this.first + (long) this.directions.size() * this.frames;
    }
}
