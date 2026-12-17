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


package de.splatgames.parison.npc.inherit;

import de.splatgames.parison.module.api.document.DocumentPath;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * An own value of a character or archetype that no longer fits the cast: a role, an expression's portrait or a team
 * field the cast does not have any more.
 *
 * <p>The value is never changed by Parison. The person keeps it (it stays as it is and stays flagged) or discards it
 * with {@link Misfits#discard(de.splatgames.parison.npc.api.character.CharacterContent, Misfit)}.
 *
 * @param kind  what kind of value it is
 * @param path  where it is in the document
 * @param value the name the cast no longer has: the role key, the expression id or the field id
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Misfit(@NotNull Kind kind, @NotNull DocumentPath path, @NotNull String value) {

    /**
     * Validates the components.
     *
     * @param kind  what kind of value it is
     * @param path  where it is
     * @param value the name the cast no longer has
     * @throws NullPointerException if an argument is {@code null}
     */
    public Misfit {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(value, "value");
    }

    /**
     * The kinds of values that can stop fitting.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * The own role names a role the cast does not have.
         */
        ROLE,

        /**
         * An own portrait belongs to an expression the cast does not have.
         */
        PORTRAIT,

        /**
         * An own team field value belongs to a field the cast does not have.
         */
        FIELD
    }
}
