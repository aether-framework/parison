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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link CoreSteps#SOUND_FADE} stores: how a sound gets louder or quieter. At 0 it ends.
 *
 * @param channel the name of the channel
 * @param to      the new volume, from 0 to 1
 * @param over    how long that takes, in milliseconds
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SoundFade(@NotNull String channel, double to, int over) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a number is out of its range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SoundFade {
        Objects.requireNonNull(channel, "channel");
        if (!(to >= 0 && to <= 1)) {
            throw new IllegalArgumentException("A volume is from 0 to 1, not " + to);
        }
        if (over < 0) {
            throw new IllegalArgumentException("A sound fades over 0 or more milliseconds, not " + over);
        }
    }
}
