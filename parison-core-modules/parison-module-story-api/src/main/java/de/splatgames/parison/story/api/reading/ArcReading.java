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
import de.splatgames.parison.story.api.arc.ArcContent;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * An arc with the name of its character.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param arc     the arc's document
 * @param name    the name of the arc's document
 * @param content the arc as it is stored
 * @param person  the character; empty while none is chosen
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ArcReading(@NotNull DocumentRef arc,
                         @NotNull String name,
                         @NotNull ArcContent content,
                         @NotNull Optional<PersonName> person) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ArcReading {
        Objects.requireNonNull(arc, "arc");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(person, "person");
    }
}
