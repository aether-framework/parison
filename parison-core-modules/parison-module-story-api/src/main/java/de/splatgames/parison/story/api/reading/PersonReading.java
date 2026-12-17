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

package de.splatgames.parison.story.api.reading;

import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Somebody of the story: a character that is in a point, has an arc, or both.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param person the character
 * @param points the points the character is in, in story order
 * @param arc    the character's arc; empty if there is none
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PersonReading(@NotNull PersonName person,
                            @NotNull @Unmodifiable List<DocumentRef> points,
                            @NotNull Optional<DocumentRef> arc) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a point is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PersonReading {
        Objects.requireNonNull(person, "person");
        points = List.copyOf(points);
        Objects.requireNonNull(arc, "arc");
    }
}
