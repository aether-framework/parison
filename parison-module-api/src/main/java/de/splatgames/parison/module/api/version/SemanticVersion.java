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

package de.splatgames.parison.module.api.version;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.result.DataResult;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A version number in the form {@code MAJOR.MINOR.PATCH}, optionally followed by a pre-release such as {@code -rc.1},
 * as defined by Semantic Versioning 2.0.0.
 *
 * <p>Parison uses semantic versions for modules and for the host API a module requires. A module's semantic version
 * describes its code and its API; the versions of its stored data are separate {@code DataVersion}s.
 *
 * <h2>Syntax</h2>
 * <ul>
 *   <li>three non-negative decimal numbers separated by dots, without leading zeros: {@code 1.0.0},
 *       {@code 0.12.3};</li>
 *   <li>an optional pre-release after a hyphen: dot-separated identifiers of ASCII letters, digits and hyphens, where
 *       numeric identifiers have no leading zeros: {@code 1.0.0-alpha}, {@code 1.0.0-rc.1};</li>
 *   <li>build metadata ({@code +build}) and a leading {@code v} are rejected, because they carry no meaning for
 *       compatibility and would let two spellings name the same version.</li>
 * </ul>
 *
 * <h2>Ordering</h2>
 * Versions compare by major, minor and patch, then a version with a pre-release is lower than the same version
 * without one, and pre-releases compare identifier by identifier: numeric identifiers numerically, others in ASCII
 * order, numeric before alphanumeric, and a shorter list before a longer one that starts with it. So
 * {@code 1.0.0-alpha < 1.0.0-alpha.1 < 1.0.0-beta < 1.0.0-rc.1 < 1.0.0}. The ordering is consistent with
 * {@link #equals(Object)}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param major      the major version
 * @param minor      the minor version
 * @param patch      the patch version
 * @param preRelease the pre-release identifiers, empty for a release
 * @author Erik Pförtner
 * @since 0.1.0
 * @see VersionRange
 */
public record SemanticVersion(@Range(from = 0, to = Integer.MAX_VALUE) int major,
                              @Range(from = 0, to = Integer.MAX_VALUE) int minor,
                              @Range(from = 0, to = Integer.MAX_VALUE) int patch,
                              @NotNull @Unmodifiable List<String> preRelease)
        implements Comparable<SemanticVersion> {

    /**
     * Encodes a version as its text, for example {@code "1.2.0-rc.1"}.
     */
    public static final Codec<SemanticVersion> CODEC = Codecs.STRING.flatXmap(
            text -> {
                final String problem = findProblem(text);
                return problem == null ? DataResult.success(parse(text)) : DataResult.error(problem);
            },
            version -> DataResult.success(version.toString()));

    /**
     * Validates the components and copies the pre-release identifiers.
     *
     * @throws NullPointerException if {@code preRelease} is {@code null} or contains {@code null}
     * @throws IllegalArgumentException if a number is negative or a pre-release identifier is malformed
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SemanticVersion {
        if (major < 0 || minor < 0 || patch < 0) {
            throw new IllegalArgumentException("Version numbers must not be negative: " + major + "." + minor + "."
                    + patch);
        }
        preRelease = List.copyOf(Objects.requireNonNull(preRelease, "preRelease"));
        for (final String identifier : preRelease) {
            final String problem = identifierProblem(identifier);
            if (problem != null) {
                throw new IllegalArgumentException("Invalid pre-release identifier \"" + identifier + "\": " + problem);
            }
        }
    }

    /**
     * Returns the release version with the given numbers.
     *
     * @param major the major version
     * @param minor the minor version
     * @param patch the patch version
     * @return the version without a pre-release
     * @throws IllegalArgumentException if a number is negative
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static SemanticVersion of(final int major, final int minor, final int patch) {
        return new SemanticVersion(major, minor, patch, List.of());
    }

    /**
     * Parses a version.
     *
     * @param text the version text, for example {@code 1.4.0} or {@code 2.0.0-rc.1}
     * @return the version
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} violates the syntax described on {@link SemanticVersion}; the
     *                                  message names the violation
     */
    @NotNull
    @Contract("_ -> new")
    public static SemanticVersion parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final String problem = findProblem(text);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        final int hyphen = text.indexOf('-');
        final String core = hyphen < 0 ? text : text.substring(0, hyphen);
        final String[] numbers = core.split("\\.", -1);
        final List<String> preRelease = hyphen < 0 ? List.of() : List.of(text.substring(hyphen + 1).split("\\.", -1));
        return new SemanticVersion(Integer.parseInt(numbers[0]), Integer.parseInt(numbers[1]),
                Integer.parseInt(numbers[2]), preRelease);
    }

    /**
     * Tells whether the version has a pre-release.
     *
     * @return {@code true} for versions such as {@code 1.0.0-rc.1}
     */
    @Contract(pure = true)
    public boolean isPreRelease() {
        return !this.preRelease.isEmpty();
    }

    /**
     * Compares two versions by the ordering described on {@link SemanticVersion}.
     *
     * @param other the version to compare with
     * @return a negative number, zero or a positive number as this version is lower than, equal to or higher than
     *         {@code other}
     */
    @Override
    @Contract(pure = true)
    public int compareTo(@NotNull final SemanticVersion other) {
        int result = Integer.compare(this.major, other.major);
        if (result == 0) {
            result = Integer.compare(this.minor, other.minor);
        }
        if (result == 0) {
            result = Integer.compare(this.patch, other.patch);
        }
        if (result != 0) {
            return result;
        }
        if (this.preRelease.isEmpty() || other.preRelease.isEmpty()) {
            return Boolean.compare(this.preRelease.isEmpty(), other.preRelease.isEmpty());
        }
        final int shared = Math.min(this.preRelease.size(), other.preRelease.size());
        for (int index = 0; index < shared; index++) {
            final int identifier = compareIdentifiers(this.preRelease.get(index), other.preRelease.get(index));
            if (identifier != 0) {
                return identifier;
            }
        }
        return Integer.compare(this.preRelease.size(), other.preRelease.size());
    }

    /**
     * Returns the version text.
     *
     * @return the text {@link #parse(String)} accepts, for example {@code 1.2.0-rc.1}
     */
    @NotNull
    @Override
    public String toString() {
        final String core = this.major + "." + this.minor + "." + this.patch;
        return this.preRelease.isEmpty() ? core : core + "-" + String.join(".", this.preRelease);
    }

    /**
     * Compares two pre-release identifiers.
     *
     * @param left  the first identifier
     * @param right the second identifier
     * @return the comparison result: numeric identifiers numerically, numeric before alphanumeric, others in ASCII
     *         order
     */
    private static int compareIdentifiers(@NotNull final String left, @NotNull final String right) {
        final boolean leftNumeric = isNumeric(left);
        final boolean rightNumeric = isNumeric(right);
        if (leftNumeric && rightNumeric) {
            final int length = Integer.compare(left.length(), right.length());
            return length != 0 ? length : left.compareTo(right);
        }
        if (leftNumeric != rightNumeric) {
            return leftNumeric ? -1 : 1;
        }
        return left.compareTo(right);
    }

    /**
     * Finds the first syntax violation of a version text.
     *
     * @param text the text to check
     * @return a description of the violation, or {@code null} if the text is a valid version
     */
    @Nullable
    private static String findProblem(@NotNull final String text) {
        final int hyphen = text.indexOf('-');
        final String core = hyphen < 0 ? text : text.substring(0, hyphen);
        final String[] numbers = core.split("\\.", -1);
        if (numbers.length != 3) {
            return "Invalid version \"" + text + "\": expected MAJOR.MINOR.PATCH, for example 1.0.0";
        }
        for (final String number : numbers) {
            if (number.isEmpty() || !isNumeric(number)) {
                return "Invalid version \"" + text + "\": \"" + number + "\" is not a number";
            }
            if (number.length() > 1 && number.charAt(0) == '0') {
                return "Invalid version \"" + text + "\": \"" + number + "\" has a leading zero";
            }
            if (number.length() > 9) {
                return "Invalid version \"" + text + "\": \"" + number + "\" is too large";
            }
        }
        if (hyphen >= 0) {
            for (final String identifier : text.substring(hyphen + 1).split("\\.", -1)) {
                final String problem = identifierProblem(identifier);
                if (problem != null) {
                    return "Invalid version \"" + text + "\": pre-release identifier \"" + identifier + "\" "
                            + problem;
                }
            }
        }
        return null;
    }

    /**
     * Finds the syntax violation of one pre-release identifier.
     *
     * @param identifier the identifier
     * @return a description of the violation, or {@code null} if the identifier is valid
     */
    @Nullable
    private static String identifierProblem(@NotNull final String identifier) {
        if (identifier.isEmpty()) {
            return "is empty";
        }
        for (int index = 0; index < identifier.length(); index++) {
            final char character = identifier.charAt(index);
            final boolean allowed = (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z')
                    || (character >= '0' && character <= '9') || character == '-';
            if (!allowed) {
                return "contains '" + character + "'; use letters, digits and hyphens";
            }
        }
        if (isNumeric(identifier) && identifier.length() > 1 && identifier.charAt(0) == '0') {
            return "has a leading zero";
        }
        return null;
    }

    /**
     * Tells whether a text consists of ASCII digits only.
     *
     * @param text the text
     * @return {@code true} if every character is {@code 0-9}; {@code false} for the empty text
     */
    private static boolean isNumeric(@NotNull final String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character < '0' || character > '9') {
                return false;
            }
        }
        return true;
    }
}
