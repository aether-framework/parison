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

package de.splatgames.parison.server.common.web;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Checks the names users give projects and documents, and the descriptions of projects.
 *
 * <p>A name has 1 to {@value #MAX_LENGTH} characters, does not start or end with white space and contains no control
 * characters such as line breaks. Leading and trailing white space is rejected rather than trimmed, so two names that
 * look alike are never stored differently. A description follows the same rules with up to
 * {@value #MAX_DESCRIPTION_LENGTH} characters, except that it may be empty, which means there is none.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Names {

    /**
     * The longest id a client may give a save.
     */
    public static final int MAX_SAVE_ID = 64;

    /**
     * The maximum number of characters of a name.
     */
    public static final int MAX_LENGTH = 100;

    /**
     * The maximum number of characters of a description.
     */
    public static final int MAX_DESCRIPTION_LENGTH = 200;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private Names() {
    }

    /**
     * Returns a name after checking it.
     *
     * @param what  what is named, for the message, for example {@code project name}
     * @param name  the name, or {@code null} if the request has none
     * @return the name
     * @throws ApiException with status 422 if the name is missing or breaks a rule
     */
    @NotNull
    @Contract("_, null -> fail")
    public static String require(@NotNull final String what, @Nullable final String name) {
        if (name == null) {
            throw ApiException.invalid("The " + what + " is missing");
        }
        if (name.isBlank()) {
            throw ApiException.invalid("The " + what + " is blank");
        }
        if (name.length() > MAX_LENGTH) {
            throw ApiException.invalid("The " + what + " has " + name.length() + " characters; the maximum is "
                    + MAX_LENGTH);
        }
        if (Character.isWhitespace(name.charAt(0)) || Character.isWhitespace(name.charAt(name.length() - 1))) {
            throw ApiException.invalid("The " + what + " starts or ends with white space");
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid("The " + what + " contains a control character such as a line break");
        }
        return name;
    }

    /**
     * Returns a description after checking it.
     *
     * @param what        what is described, for the message, for example {@code project description}
     * @param description the description; {@code null} or empty for none
     * @return the description, or {@code null} if {@code description} is {@code null} or empty
     * @throws ApiException with status 422 if the description is blank but not empty, is longer than
     *                      {@value #MAX_DESCRIPTION_LENGTH} characters, starts or ends with white space or contains a
     *                      control character
     */
    @Nullable
    public static String description(@NotNull final String what, @Nullable final String description) {
        if (description == null || description.isEmpty()) {
            return null;
        }
        if (description.isBlank()) {
            throw ApiException.invalid("The " + what + " is blank; send an empty text for no description");
        }
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            throw ApiException.invalid("The " + what + " has " + description.length() + " characters; the maximum "
                    + "is " + MAX_DESCRIPTION_LENGTH);
        }
        if (Character.isWhitespace(description.charAt(0))
                || Character.isWhitespace(description.charAt(description.length() - 1))) {
            throw ApiException.invalid("The " + what + " starts or ends with white space");
        }
        if (description.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid("The " + what + " contains a control character such as a line break");
        }
        return description;
    }

    /**
     * Returns the version a change request expects, after checking that it was sent.
     *
     * @param version the version from the request, or {@code null} if it has none
     * @return the version
     * @throws ApiException with status 422 if the version is missing
     */
    @Contract("null -> fail")
    public static long requireVersion(@Nullable final Long version) {
        if (version == null) {
            throw ApiException.invalid("The version is missing; send the version you read, so a concurrent change "
                    + "is not overwritten");
        }
        return version;
    }

    /**
     * Returns the id a client gave a save, after checking its form.
     *
     * <p>The id is opaque to the server: it only compares it with the id of the save that wrote what is stored. Its
     * form is bounded so it fits its column and reads the same in every log: 1 to {@value #MAX_SAVE_ID} of the
     * characters {@code A-Z}, {@code a-z}, {@code 0-9}, {@code -} and {@code _}; a UUID fits.
     *
     * @param saveId the id from the request, or {@code null} if it has none
     * @return the id, or {@code null} if the request has none
     * @throws ApiException with status 422 if the id is empty, too long or holds another character
     */
    @Nullable
    @Contract("null -> null; !null -> !null")
    public static String saveId(@Nullable final String saveId) {
        if (saveId == null) {
            return null;
        }
        boolean valid = !saveId.isEmpty() && saveId.length() <= MAX_SAVE_ID;
        for (int index = 0; valid && index < saveId.length(); index++) {
            final char character = saveId.charAt(index);
            valid = (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z')
                    || (character >= '0' && character <= '9') || character == '-' || character == '_';
        }
        if (!valid) {
            throw ApiException.invalid("The save id is not valid; send 1 to " + MAX_SAVE_ID + " of the characters "
                    + "A-Z, a-z, 0-9, - and _, such as a UUID, or leave it out");
        }
        return saveId;
    }

    /**
     * Adds what a document is now to the refusal of a change that was based on an older version of it: the member
     * {@code currentVersion}, and {@code currentSaveId} when the save that produced that version had an id.
     *
     * <p>With them a client need not read the version out of the refusal's text, and one whose save was stored but
     * never answered recognizes its own id.
     *
     * @param refusal        the refusal
     * @param currentVersion the document's version now
     * @param currentSaveId  the id its client gave the save that produced that version, or {@code null}
     * @return the refusal
     */
    @NotNull
    public static ApiException outdated(@NotNull final ApiException refusal,
                                        final long currentVersion,
                                        @Nullable final String currentSaveId) {
        refusal.with("currentVersion", currentVersion);
        return currentSaveId == null ? refusal : refusal.with("currentSaveId", currentSaveId);
    }
}
