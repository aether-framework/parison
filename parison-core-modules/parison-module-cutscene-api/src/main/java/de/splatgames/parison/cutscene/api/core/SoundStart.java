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

package de.splatgames.parison.cutscene.api.core;

import de.splatgames.parison.module.api.reference.AssetRef;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link CoreSteps#SOUND_START} stores: what is heard from now on.
 *
 * <p>On each channel one sound plays at a time; a new one takes the place of the one before.
 *
 * @param channel the name of the channel, such as {@code "music"}
 * @param file    the sound
 * @param loops   whether it starts again at its end
 * @param fade    how long it takes to reach its volume, in milliseconds; empty for at once
 * @param volume  the volume, from 0 to 1; empty for 1
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SoundStart(@NotNull String channel,
                         @NotNull AssetRef file,
                         boolean loops,
                         @NotNull Optional<Integer> fade,
                         @NotNull Optional<Double> volume) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a number is out of its range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SoundStart {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(fade, "fade");
        Objects.requireNonNull(volume, "volume");
        if (fade.isPresent() && fade.get() < 0) {
            throw new IllegalArgumentException("A sound fades in over 0 or more milliseconds, not " + fade.get());
        }
        if (volume.isPresent() && !(volume.get() >= 0 && volume.get() <= 1)) {
            throw new IllegalArgumentException("A volume is from 0 to 1, not " + volume.get());
        }
    }
}
