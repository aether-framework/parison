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

package de.splatgames.parison.module.api.internal;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The syntax of a module id and of its segments, shared by {@link ModuleId} and the names that follow the same rules:
 * document types, illustrations and the entries, screenshots and places of release notes.
 *
 * <p>A segment starts with a lower-case ASCII letter, continues with lower-case letters and digits, and may hold
 * single hyphens between them; an id is two or more segments joined by single dots. The length limit is the caller's
 * concern, because it differs between an id and a name.
 *
 * <p>The class is thread-safe. It is internal to Parison and not for modules; a module checks an id with
 * {@link ModuleId#isValid(String)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class IdSyntax {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private IdSyntax() {
    }

    /**
     * Tells whether a text is a valid single segment: what may stand between two dots of an id.
     *
     * <p>Document type names, illustration names and the names in release notes follow the same rules, so
     * {@link DocumentType} and the declaration checks use this method.
     *
     * @param segment the text to check
     * @return {@code true} if {@code segment} is not empty, contains no dot and follows the segment rules, regardless
     *         of its length
     */
    public static boolean isValidSegment(@NotNull final String segment) {
        return !segment.isEmpty() && segment.indexOf('.') < 0 && problem("a." + segment) == null;
    }

    /**
     * Finds the first violation of the segment and separator rules, without checking the length.
     *
     * <p>The check is a single left-to-right pass instead of a regular expression, so the message can name the exact
     * position of the first offending character.
     *
     * @param value the non-empty text to check
     * @return a description of the first violation, or {@code null} if the text follows the rules
     */
    @Nullable
    public static String problem(@NotNull final String value) {
        int segments = 1;
        int segmentStart = 0;
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            final boolean atSegmentStart = index == segmentStart;
            if (character == '.') {
                if (atSegmentStart) {
                    return "empty segment at position " + index;
                }
                if (value.charAt(index - 1) == '-') {
                    return "segment ends with a hyphen at position " + (index - 1);
                }
                segments++;
                segmentStart = index + 1;
            } else if (character == '-') {
                if (atSegmentStart) {
                    return "segment starts with a hyphen at position " + index;
                }
                if (value.charAt(index - 1) == '-') {
                    return "consecutive hyphens at position " + index;
                }
            } else if (character >= '0' && character <= '9') {
                if (atSegmentStart) {
                    return "segment starts with a digit at position " + index;
                }
            } else if (character < 'a' || character > 'z') {
                return "character '" + character + "' at position " + index
                        + " is not allowed; use lower-case letters a-z, digits, single hyphens and dots";
            }
        }
        final char last = value.charAt(value.length() - 1);
        if (last == '.') {
            return "empty segment at position " + value.length();
        }
        if (last == '-') {
            return "segment ends with a hyphen at position " + (value.length() - 1);
        }
        if (segments < 2) {
            return "the id needs a namespace and a name, for example \"acme." + value + "\"";
        }
        return null;
    }

    /**
     * Tells whether a text is a Java package or binary class name: dot-separated Java identifiers, with {@code $} for
     * nested classes.
     *
     * @param text the text to check
     * @return {@code true} for names such as {@code com.example.Module} or {@code com.example.Outer$Module}
     */
    public static boolean isBinaryName(@NotNull final String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (final String part : text.split("\\.", -1)) {
            if (part.isEmpty() || !Character.isJavaIdentifierStart(part.charAt(0))
                    || !part.chars().allMatch(Character::isJavaIdentifierPart)) {
                return false;
            }
        }
        return true;
    }
}
