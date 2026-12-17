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

package de.splatgames.parison.server.common.names;

import de.splatgames.parison.server.common.web.ApiException;
import java.text.Normalizer;
import java.util.Locale;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Checks the names of folders and documents and tells when two of them count as the same.
 *
 * <p>A name is kept as typed. It has 1 to {@value #MAX_LENGTH} characters, does not start or end with white space and
 * contains no control character such as a line break; it contains neither {@code /} nor {@code \}, which separate
 * folders in every path; and it is not made only of dots, which file systems read as the folder itself or its parent.
 * Everything else is allowed, Unicode included: characters some systems cannot store, such as {@code ?} or {@code :},
 * are escaped only when a project is exported ({@link ExportPaths#segment(String)}).
 *
 * <p>Names are unique per folder across folders and documents of every type, compared by their
 * {@linkplain #key(String) key}: the name in Unicode normalization form NFC with its case folded, so {@code Harbor} and
 * {@code HARBOR} clash, as they would on the case-insensitive file systems of Windows and macOS.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportPaths
 */
public final class EntryNames {

    /**
     * The maximum number of characters of a name.
     */
    public static final int MAX_LENGTH = 100;

    /**
     * Prevents instantiation; the class only holds the rules.
     */
    private EntryNames() {
    }

    /**
     * Returns a name after checking it.
     *
     * @param what the kind of name for the message, such as {@code "folder name"}
     * @param name the name to check, or {@code null} if the request has none
     * @return {@code name}, unchanged
     * @throws ApiException with status 422 if the name is missing or breaks a rule; the detail says which and why
     */
    @NotNull
    @Contract("_, null -> fail")
    public static String require(@NotNull final String what, @Nullable final String name) {
        final String problem = problem(name);
        if (problem != null || name == null) {
            throw ApiException.invalid("The " + what + " " + (problem == null ? "is missing" : problem));
        }
        return name;
    }

    /**
     * Tells what is wrong with a name.
     *
     * @param name the name, or {@code null}
     * @return the end of a sentence that starts with the kind of name, such as {@code "is blank"}, or {@code null} if
     *         the name is valid
     */
    @Nullable
    public static String problem(@Nullable final String name) {
        if (name == null) {
            return "is missing";
        }
        if (name.isBlank()) {
            return "is blank";
        }
        if (name.length() > MAX_LENGTH) {
            return "has " + name.length() + " characters; the maximum is " + MAX_LENGTH;
        }
        if (Character.isWhitespace(name.charAt(0)) || Character.isWhitespace(name.charAt(name.length() - 1))) {
            return "starts or ends with white space";
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            return "contains a control character such as a line break";
        }
        if (name.indexOf('/') >= 0) {
            return "contains /, which separates folders; create a folder inside the folder instead";
        }
        if (name.indexOf('\\') >= 0) {
            return "contains \\, which separates folders on Windows; create a folder inside the folder instead";
        }
        if (name.chars().allMatch(character -> character == '.')) {
            return "is made only of dots, which file systems read as a folder itself or its parent";
        }
        return null;
    }

    /**
     * Returns the key two names are compared by.
     *
     * <p>The key is the name in normalization form NFC, upper-cased and then lower-cased in the root locale, and in
     * NFC again. Upper-casing first folds characters that have no single lower-case partner, so {@code STRASSE} and
     * {@code straße} share the key {@code strasse}. The key is stored beside the name, so a clash is one lookup.
     *
     * @param name the name
     * @return the key, at most four times as long as the name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static String key(@NotNull final String name) {
        final String composed = Normalizer.normalize(name, Normalizer.Form.NFC);
        return Normalizer.normalize(composed.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT),
                Normalizer.Form.NFC);
    }

    /**
     * Returns a name with a number added, for a name that clashes when contents move to another folder.
     *
     * @param name   the name, a valid one
     * @param number the number to add, at least 2
     * @return {@code "<name> (<number>)"}, the name shortened at its end where needed so the result has at most
     *         {@value #MAX_LENGTH} characters and stays valid
     * @throws IllegalArgumentException if {@code number} is below 2
     * @throws NullPointerException     if {@code name} is {@code null}
     */
    @NotNull
    public static String numbered(@NotNull final String name, final int number) {
        if (number < 2) {
            throw new IllegalArgumentException("The number must be at least 2; it is " + number);
        }
        final String suffix = " (" + number + ")";
        final String cut = name.length() + suffix.length() <= MAX_LENGTH ? name
                : name.substring(0, MAX_LENGTH - suffix.length());
        final String whole = !cut.isEmpty() && Character.isHighSurrogate(cut.charAt(cut.length() - 1))
                ? cut.substring(0, cut.length() - 1) : cut;
        return whole.stripTrailing() + suffix;
    }
}
