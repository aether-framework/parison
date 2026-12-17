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
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link CoreSteps#FLASH} stores: how the picture lights up.
 *
 * <p>Flashes can cause seizures. The numbers are stored so that a scene can be checked for them.
 *
 * @param color    the color, such as {@code "#ffffff"}; empty for white
 * @param strength how much of the picture the color covers at the brightest moment, from 0 to 1
 * @param times    how often
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Flash(@NotNull Optional<String> color, double strength, int times) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a number is out of its range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Flash {
        Objects.requireNonNull(color, "color");
        if (!(strength >= 0 && strength <= 1)) {
            throw new IllegalArgumentException("A flash has a strength from 0 to 1, not " + strength);
        }
        if (times < 1) {
            throw new IllegalArgumentException("A picture flashes once or more, not " + times + " times");
        }
    }
}
