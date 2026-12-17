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
 * What {@link CoreSteps#FADE} stores: whether the picture goes away or comes back.
 *
 * @param covers {@code true} if a color covers the picture afterward, {@code false} if the picture is there again
 * @param color  the color, such as {@code "#000000"}; empty for black
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Fade(boolean covers, @NotNull Optional<String> color) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Fade {
        Objects.requireNonNull(color, "color");
    }
}
