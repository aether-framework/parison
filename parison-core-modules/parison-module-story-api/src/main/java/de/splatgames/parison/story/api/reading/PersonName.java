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

import de.splatgames.parison.npc.api.reference.CharacterRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A character the story refers to, with its name.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the character
 * @param presence  whether the character could be read
 * @param name      the character's name; empty if it has none or could not be read
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PersonName(@NotNull CharacterRef character, @NotNull Presence presence, @NotNull String name) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a character that could not be read has a name
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PersonName {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(presence, "presence");
        Objects.requireNonNull(name, "name");
        if (presence != Presence.FOUND && !name.isEmpty()) {
            throw new IllegalArgumentException("A character that cannot be read has no name");
        }
    }

    /**
     * Returns the document id of the character.
     *
     * @return the id
     */
    @NotNull
    public String id() {
        return this.character.character().id();
    }

    /**
     * Returns what to call the character in a list or a sentence.
     *
     * @return the name, or the id while there is none
     */
    @NotNull
    public String label() {
        return this.name.isBlank() ? this.id() : this.name;
    }
}
