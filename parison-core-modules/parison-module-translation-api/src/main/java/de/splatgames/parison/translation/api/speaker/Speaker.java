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
package de.splatgames.parison.translation.api.speaker;

import de.splatgames.parison.module.api.reference.AssetRef;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * How Translation shows a speaker that is a document of another module: its current name and, if it has one, a
 * portrait.
 *
 * <p>A {@link SpeakerSource} answers it for a {@link de.splatgames.parison.translation.api.SpeakerRef}. The name is
 * the one translators read next to the line; it follows the referenced document, so renaming a character renames the
 * speaker of all its lines.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name     the speaker's name, 1 to {@value #MAX_NAME_LENGTH} characters without control characters
 * @param portrait a picture of the speaker from the project's files, or empty for none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SpeakerSource
 */
public record Speaker(@NotNull String name, @NotNull Optional<AssetRef> portrait) {

    /**
     * The maximum number of characters (code points) of a name, the same as of a speaker typed into a table.
     */
    public static final int MAX_NAME_LENGTH = 100;

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty, longer than {@value #MAX_NAME_LENGTH} characters or
     *                                  holds a control character
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Speaker {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(portrait, "portrait");
        if (!isValidName(name)) {
            throw new IllegalArgumentException("A speaker's name has 1 to " + MAX_NAME_LENGTH
                    + " characters without control characters, unlike \"" + name + "\"");
        }
    }

    /**
     * Tells whether a text is a valid name: 1 to {@value #MAX_NAME_LENGTH} code points and no control character.
     *
     * @param name the text
     * @return {@code true} if it is a valid name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValidName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final int length = name.codePointCount(0, name.length());
        return length >= 1 && length <= MAX_NAME_LENGTH
                && name.codePoints().noneMatch(c -> Character.getType(c) == Character.CONTROL);
    }
}
