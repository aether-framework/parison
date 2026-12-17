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

package de.splatgames.parison.module.api.tool.internal;

import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The checks the declarations of tools, prompts, resources and scopes share: one value declared exactly once, and the
 * form of titles and descriptions.
 *
 * <p>The class is internal to Parison and not for modules. It is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Declarations {

    /**
     * The most characters of a title.
     */
    public static final int MAX_TITLE_LENGTH = 64;

    /**
     * The most characters of a description.
     */
    public static final int MAX_DESCRIPTION_LENGTH = 1024;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Declarations() {
    }

    /**
     * Returns the one value of a setting that must be declared exactly once.
     *
     * @param <V>      the value type
     * @param values   every declared value, in order
     * @param what     what the value is, for example {@code the title of tool acme.terms_read}
     * @param example  how to declare it, for the message
     * @param problems receives a problem if the value is missing or repeated
     * @return the value, or {@code null} if it is missing or repeated
     */
    @Nullable
    public static <V> V once(@NotNull final List<V> values,
                             @NotNull final String what,
                             @NotNull final String example,
                             @NotNull final List<String> problems) {
        if (values.isEmpty()) {
            problems.add(capitalized(what) + " is missing; declare it with " + example);
            return null;
        }
        if (values.size() > 1) {
            problems.add(capitalized(what) + " is declared " + values.size() + " times; declare it once");
            return null;
        }
        return values.getFirst();
    }

    /**
     * Checks the form of a title: not blank, at most {@value #MAX_TITLE_LENGTH} characters, no line breaks.
     *
     * @param title    the title, or {@code null} if it is missing
     * @param what     what the title belongs to, for the message
     * @param problems receives the problem
     * @return the title if it is valid, else {@code null}
     */
    @Nullable
    public static String title(@Nullable final String title,
                               @NotNull final String what,
                               @NotNull final List<String> problems) {
        return text(title, "The title of " + what, MAX_TITLE_LENGTH, false, problems);
    }

    /**
     * Checks the form of a description: not blank, at most {@value #MAX_DESCRIPTION_LENGTH} characters.
     *
     * @param description the description, or {@code null} if it is missing
     * @param what        what the description belongs to, for the message
     * @param problems    receives the problem
     * @return the description if it is valid, else {@code null}
     */
    @Nullable
    public static String description(@Nullable final String description,
                                     @NotNull final String what,
                                     @NotNull final List<String> problems) {
        return text(description, "The description of " + what, MAX_DESCRIPTION_LENGTH, true, problems);
    }

    /**
     * Checks the form of a text.
     *
     * @param text       the text, or {@code null} if it is missing
     * @param what       what the text is, capitalized, for the message
     * @param maxLength  the most characters
     * @param lineBreaks whether line breaks are allowed
     * @param problems   receives the problem
     * @return the text if it is valid, else {@code null}
     */
    @Nullable
    private static String text(@Nullable final String text,
                               @NotNull final String what,
                               final int maxLength,
                               final boolean lineBreaks,
                               @NotNull final List<String> problems) {
        if (text == null) {
            return null;
        }
        if (text.isBlank()) {
            problems.add(what + " is blank");
            return null;
        }
        if (text.length() > maxLength) {
            problems.add(what + " has " + text.length() + " characters; the most are " + maxLength);
            return null;
        }
        if (!lineBreaks && (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0)) {
            problems.add(what + " has a line break; write it on one line");
            return null;
        }
        return text;
    }

    /**
     * Returns a text with its first letter in upper case.
     *
     * @param text the text
     * @return the capitalized text
     */
    @NotNull
    private static String capitalized(@NotNull final String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
