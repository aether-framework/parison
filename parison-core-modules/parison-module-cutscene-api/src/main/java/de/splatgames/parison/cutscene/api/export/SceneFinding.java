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

package de.splatgames.parison.cutscene.api.export;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Something in a scene that an engine does not play: the export is refused, or it leaves that out.
 *
 * @param what  what the scene needs, such as "A set length"
 * @param why   why the export may leave it out, in the words of its author; empty if it refuses the scene
 * @param steps the ids of the steps that need it, in order; empty if it is about the scene as a whole
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SceneFinding(@NotNull LocalizedText what, @NotNull Optional<LocalizedText> why,
                           @NotNull @Unmodifiable List<String> steps) {

    /**
     * Copies the steps.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SceneFinding {
        Objects.requireNonNull(what, "what");
        Objects.requireNonNull(why, "why");
        steps = List.copyOf(steps);
    }

    /**
     * Tells whether the export refuses the scene because of this.
     *
     * @return {@code false} if it exports the scene without it
     */
    public boolean refuses() {
        return this.why.isEmpty();
    }
}
