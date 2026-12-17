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

import de.splatgames.parison.cutscene.api.scene.Spot;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link CoreSteps#CAMERA} stores: what the camera moves to, and how close it goes.
 *
 * @param to   the middle of the picture from now on; empty to go back to the player
 * @param zoom how close, 1 is the usual size; empty for as before
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Camera(@NotNull Optional<Spot> to, @NotNull Optional<Double> zoom) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a number is out of its range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Camera {
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(zoom, "zoom");
        if (zoom.isPresent() && !(zoom.get() > 0)) {
            throw new IllegalArgumentException("A zoom is more than 0, not " + zoom.get());
        }
    }
}
