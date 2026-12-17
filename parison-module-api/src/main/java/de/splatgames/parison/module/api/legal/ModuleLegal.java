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

package de.splatgames.parison.module.api.legal;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a module declares about its license, checked.
 *
 * <p>A module declares it with {@link LegalSpec}; the module manifest carries it as its optional {@code legal}
 * section, and the server shows it under "Legal information". Every value is optional.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A license is an SPDX identifier or expression such as {@code Apache-2.0} or {@code MIT OR Apache-2.0}: at
 *       most {@value #MAX_LICENSE_LENGTH} characters of letters, digits, {@code .}, {@code +}, {@code -},
 *       parentheses and single spaces, starting with a letter, digit or parenthesis.</li>
 *   <li>The copyright line, a trademark line, a name and a version are not blank, contain no control character and
 *       are at most {@value #MAX_LINE_LENGTH} ({@value #MAX_NAME_LENGTH} for names and versions) characters.</li>
 *   <li>A notice is not blank, has at most {@value #MAX_NOTICE_LENGTH} characters and may contain line breaks; each
 *       translation is keyed by a well-formed BCP 47 language tag.</li>
 *   <li>A resource is a relative path inside the module's jar of letters, digits, {@code .}, {@code _}, {@code -} and
 *       {@code /}, without {@code ..} segments, at most {@value #MAX_LINE_LENGTH} characters.</li>
 *   <li>At most {@value #MAX_ENTRIES} third-party components and {@value #MAX_ENTRIES} trademarks.</li>
 * </ul>
 *
 * @param license           the module's license, or empty if it declares none
 * @param copyright         the copyright line, or empty
 * @param licenseText       the resource that holds the license text, or empty
 * @param thirdParty        the bundled third-party components in declaration order
 * @param trademarks        the trademark lines in declaration order
 * @param notice            the free-text notice in the module's own language, or empty
 * @param noticeTranslations the notice in other languages by language tag, sorted by tag
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LegalSpec
 */
public record ModuleLegal(@NotNull Optional<String> license,
                          @NotNull Optional<String> copyright,
                          @NotNull Optional<String> licenseText,
                          @NotNull @Unmodifiable List<ThirdPartyNotice> thirdParty,
                          @NotNull @Unmodifiable List<String> trademarks,
                          @NotNull Optional<String> notice,
                          @NotNull @Unmodifiable Map<String, String> noticeTranslations) {

    /**
     * The maximum number of characters of a license expression.
     */
    public static final int MAX_LICENSE_LENGTH = 100;

    /**
     * The maximum number of characters of a copyright line, a trademark line or a resource path.
     */
    public static final int MAX_LINE_LENGTH = 300;

    /**
     * The maximum number of characters of a component name or version.
     */
    public static final int MAX_NAME_LENGTH = 100;

    /**
     * The maximum number of characters of a notice.
     */
    public static final int MAX_NOTICE_LENGTH = 4000;

    /**
     * The maximum number of third-party components and of trademarks.
     */
    public static final int MAX_ENTRIES = 500;

    /**
     * The shape of a license identifier or expression.
     */
    private static final Pattern LICENSE = Pattern.compile("[A-Za-z0-9(][A-Za-z0-9.+\\-() ]*");

    /**
     * The shape of a resource path.
     */
    private static final Pattern RESOURCE = Pattern.compile("[A-Za-z0-9._\\-]+(?:/[A-Za-z0-9._\\-]+)*");

    /**
     * Validates the components and copies the collections.
     *
     * @throws NullPointerException if a component is {@code null} or a collection contains {@code null}
     * @throws IllegalArgumentException if a value breaks the rules above; the message names the value and the rule
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleLegal {
        Objects.requireNonNull(license, "license");
        Objects.requireNonNull(copyright, "copyright");
        Objects.requireNonNull(licenseText, "licenseText");
        Objects.requireNonNull(notice, "notice");
        if (license.isPresent()) {
            checkLicense("The license", license.get());
        }
        if (copyright.isPresent()) {
            checkLine("The copyright line", copyright.get(), MAX_LINE_LENGTH);
        }
        if (licenseText.isPresent()) {
            checkResource("The license text", licenseText.get());
        }
        thirdParty = List.copyOf(Objects.requireNonNull(thirdParty, "thirdParty"));
        trademarks = List.copyOf(Objects.requireNonNull(trademarks, "trademarks"));
        if (thirdParty.size() > MAX_ENTRIES || trademarks.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("A module declares at most " + MAX_ENTRIES
                    + " third-party components and " + MAX_ENTRIES + " trademarks");
        }
        for (final String trademark : trademarks) {
            checkLine("A trademark line", trademark, MAX_LINE_LENGTH);
        }
        if (notice.isPresent()) {
            checkNotice("The notice", notice.get());
        }
        final TreeMap<String, String> sorted = new TreeMap<>();
        for (final Map.Entry<String, String> entry : Objects.requireNonNull(noticeTranslations,
                "noticeTranslations").entrySet()) {
            final String tag = Objects.requireNonNull(entry.getKey(), "tag");
            if (!de.splatgames.parison.module.api.work.ProgressFacet.isLanguageTag(tag)) {
                throw new IllegalArgumentException("The notice translation tag \"" + tag + "\" is not a well-formed "
                        + "BCP 47 language tag; use a tag such as de, ja or pt-BR");
            }
            checkNotice("The notice for \"" + tag + "\"", Objects.requireNonNull(entry.getValue(), "translation"));
            sorted.put(tag, entry.getValue());
        }
        noticeTranslations = Collections.unmodifiableMap(sorted);
        if (!noticeTranslations.isEmpty() && notice.isEmpty()) {
            throw new IllegalArgumentException("A notice translation needs the default notice; declare "
                    + "notice(\"...\") first");
        }
    }

    /**
     * Returns the declaration of a module that declares nothing.
     *
     * @return a declaration without any value
     */
    @NotNull
    public static ModuleLegal empty() {
        return new ModuleLegal(Optional.empty(), Optional.empty(), Optional.empty(), List.of(), List.of(),
                Optional.empty(), Map.of());
    }

    /**
     * Tells whether the declaration holds no value at all.
     *
     * @return {@code true} if nothing is declared
     */
    public boolean isEmpty() {
        return this.equals(empty());
    }

    /**
     * Checks a license identifier or expression.
     *
     * @param what    what is checked, for the message
     * @param license the value
     * @throws IllegalArgumentException if the value breaks the rules of the class comment
     */
    @ApiStatus.Internal
    static void checkLicense(@NotNull final String what, @NotNull final String license) {
        if (license.length() > MAX_LICENSE_LENGTH || !LICENSE.matcher(license).matches()
                || license.contains("  ") || license.endsWith(" ")) {
            throw new IllegalArgumentException(what + " \"" + abbreviate(license) + "\" is not an SPDX identifier or "
                    + "expression of at most " + MAX_LICENSE_LENGTH + " characters; use for example Apache-2.0 or "
                    + "MIT OR Apache-2.0");
        }
    }

    /**
     * Checks a one-line value.
     *
     * @param what  what is checked, for the message
     * @param value the value
     * @param max   the maximum length
     * @throws IllegalArgumentException if the value is blank, too long or holds a control character
     */
    @ApiStatus.Internal
    static void checkLine(@NotNull final String what, @NotNull final String value, final int max) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " is blank; declare a text or leave it out");
        }
        if (value.length() > max) {
            throw new IllegalArgumentException(what + " has " + value.length() + " characters, at most " + max
                    + " are allowed");
        }
        if (value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(what + " contains a control character such as a line break");
        }
    }

    /**
     * Checks a resource path.
     *
     * @param what what is checked, for the message
     * @param path the path
     * @throws IllegalArgumentException if the path is not a relative resource path
     */
    @ApiStatus.Internal
    static void checkResource(@NotNull final String what, @NotNull final String path) {
        if (path.length() > MAX_LINE_LENGTH || !RESOURCE.matcher(path).matches()
                || java.util.Arrays.asList(path.split("/")).contains("..")) {
            throw new IllegalArgumentException(what + " names the resource \"" + abbreviate(path) + "\", which is not "
                    + "a relative path inside the jar such as META-INF/LICENSE");
        }
    }

    /**
     * Checks a notice.
     *
     * @param what  what is checked, for the message
     * @param value the notice
     * @throws IllegalArgumentException if the notice is blank, too long or holds a control character other than a
     *                                  line break or tab
     */
    private static void checkNotice(@NotNull final String what, @NotNull final String value) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " is blank; declare a text or leave it out");
        }
        if (value.length() > MAX_NOTICE_LENGTH) {
            throw new IllegalArgumentException(what + " has " + value.length() + " characters, at most "
                    + MAX_NOTICE_LENGTH + " are allowed");
        }
        if (value.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t' && c != '\r')) {
            throw new IllegalArgumentException(what + " contains a control character other than a line break");
        }
    }

    /**
     * Shortens a value for a message.
     *
     * @param value the value
     * @return the value, cut after 60 characters
     */
    @NotNull
    private static String abbreviate(@NotNull final String value) {
        final String clean = value.replaceAll("\\p{Cntrl}", " ");
        return clean.length() > 60 ? clean.substring(0, 60) + "..." : clean;
    }
}
