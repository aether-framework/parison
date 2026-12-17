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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A set of {@link SemanticVersion}s that a dependency accepts, such as {@code ^1.2} for "1.2 or any later 1.x".
 *
 * <p>A module states with ranges which host API versions it runs on and which versions of other modules it works
 * with. The syntax follows the ranges npm uses, restricted to the forms below.
 *
 * <h2>Syntax</h2>
 * A range is one or more comparators separated by single spaces; a version matches the range when it satisfies every
 * comparator. A comparator is one of:
 * <ul>
 *   <li>{@code 1.2.3}: exactly this version;</li>
 *   <li>{@code ^1.2.3}: compatible changes, the leftmost non-zero number stays: {@code >=1.2.3 <2.0.0};
 *       {@code ^0.2.3} is {@code >=0.2.3 <0.3.0} and {@code ^0.0.3} is {@code >=0.0.3 <0.0.4};</li>
 *   <li>{@code ~1.2.3}: patch changes only: {@code >=1.2.3 <1.3.0};</li>
 *   <li>{@code >=}, {@code >}, {@code <=}, {@code <} or {@code =} followed by a version.</li>
 * </ul>
 * After {@code ^} and {@code ~} the minor and patch numbers may be left out and count as zero: {@code ^1.2} is
 * {@code ^1.2.0}. Every other version must be complete. Blanks around the whole text are not allowed.
 *
 * <h2>Pre-releases</h2>
 * A pre-release version, such as {@code 2.0.0-rc.1}, matches only if one of the comparators names a pre-release of the
 * same {@code MAJOR.MINOR.PATCH}. Without this rule {@code ^1.0.0} would accept {@code 2.0.0-rc.1}, which sorts below
 * {@code 2.0.0}. So {@code >=2.0.0-rc.1 <3.0.0} accepts {@code 2.0.0-rc.2} and {@code 2.0.0}, but not
 * {@code 2.1.0-beta}.
 *
 * <p>Instances are immutable and thread-safe; two ranges are equal when their texts are equal.
 *
 * @param text the range text, for example {@code ^1.2}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SemanticVersion
 */
public record VersionRange(@NotNull String text) {

    /**
     * Encodes a range as its text, for example {@code "^1.2"}.
     */
    public static final Codec<VersionRange> CODEC = Codecs.STRING.flatXmap(
            text -> {
                try {
                    return DataResult.success(new VersionRange(text));
                } catch (final IllegalArgumentException exception) {
                    return DataResult.error(Objects.requireNonNull(exception.getMessage()));
                }
            },
            range -> DataResult.success(range.text()));

    /**
     * Validates the text.
     *
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} violates the syntax described on {@link VersionRange}; the
     *                                  message names the offending comparator
     */
    @SuppressWarnings("RequireJavadocComplete")
    public VersionRange {
        Objects.requireNonNull(text, "text");
        comparators(text);
    }

    /**
     * Parses a range.
     *
     * @param text the range text
     * @return the range
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} violates the syntax described on {@link VersionRange}
     */
    @NotNull
    @Contract("_ -> new")
    public static VersionRange parse(@NotNull final String text) {
        return new VersionRange(text);
    }

    /**
     * Tells whether a version lies in the range.
     *
     * @param version the version to check
     * @return {@code true} if {@code version} satisfies every comparator and the pre-release rule
     * @throws NullPointerException if {@code version} is {@code null}
     */
    @Contract(pure = true)
    public boolean matches(@NotNull final SemanticVersion version) {
        Objects.requireNonNull(version, "version");
        final List<Comparator> comparators = comparators(this.text);
        for (final Comparator comparator : comparators) {
            if (!comparator.test(version)) {
                return false;
            }
        }
        if (!version.isPreRelease()) {
            return true;
        }
        for (final Comparator comparator : comparators) {
            final SemanticVersion bound = comparator.version();
            if (bound.isPreRelease() && bound.major() == version.major() && bound.minor() == version.minor()
                    && bound.patch() == version.patch()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the range text.
     *
     * @return the same text as {@link #text()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }

    /**
     * Splits a range text into its comparators, expanding {@code ^} and {@code ~} into a lower and an upper bound.
     *
     * @param text the range text
     * @return the comparators in text order
     * @throws IllegalArgumentException if the text is malformed
     */
    @NotNull
    @Unmodifiable
    private static List<Comparator> comparators(@NotNull final String text) {
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Invalid version range \"\": the range is empty");
        }
        final List<Comparator> result = new ArrayList<>();
        for (final String part : text.split(" ", -1)) {
            if (part.isEmpty()) {
                throw new IllegalArgumentException("Invalid version range \"" + text
                        + "\": comparators are separated by exactly one space");
            }
            try {
                result.addAll(comparatorsOf(part));
            } catch (final IllegalArgumentException exception) {
                throw new IllegalArgumentException("Invalid version range \"" + text + "\": comparator \"" + part
                        + "\": " + exception.getMessage(), exception);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Turns one comparator text into one or two comparators.
     *
     * @param part the comparator text, such as {@code ^1.2} or {@code >=1.0.0}
     * @return the comparators
     * @throws IllegalArgumentException if the comparator is malformed
     */
    @NotNull
    private static List<Comparator> comparatorsOf(@NotNull final String part) {
        if (part.startsWith("^")) {
            final SemanticVersion lower = partial(part.substring(1));
            final SemanticVersion upper;
            if (lower.major() > 0) {
                upper = SemanticVersion.of(lower.major() + 1, 0, 0);
            } else if (lower.minor() > 0) {
                upper = SemanticVersion.of(0, lower.minor() + 1, 0);
            } else {
                upper = SemanticVersion.of(0, 0, lower.patch() + 1);
            }
            return List.of(new Comparator(Operator.AT_LEAST, lower), new Comparator(Operator.BELOW, upper));
        }
        if (part.startsWith("~")) {
            final SemanticVersion lower = partial(part.substring(1));
            return List.of(new Comparator(Operator.AT_LEAST, lower),
                    new Comparator(Operator.BELOW, SemanticVersion.of(lower.major(), lower.minor() + 1, 0)));
        }
        for (final Operator operator : Operator.BY_SYMBOL_LENGTH) {
            if (part.startsWith(operator.symbol())) {
                return List.of(new Comparator(operator, SemanticVersion.parse(part.substring(
                        operator.symbol().length()))));
            }
        }
        return List.of(new Comparator(Operator.EQUAL, SemanticVersion.parse(part)));
    }

    /**
     * Parses a version whose minor and patch numbers may be left out.
     *
     * @param text the version text, such as {@code 1}, {@code 1.2} or {@code 1.2.3-rc.1}
     * @return the version with left-out numbers set to zero
     * @throws IllegalArgumentException if the text is malformed
     */
    @NotNull
    private static SemanticVersion partial(@NotNull final String text) {
        final int hyphen = text.indexOf('-');
        final String core = hyphen < 0 ? text : text.substring(0, hyphen);
        final long dots = core.chars().filter(character -> character == '.').count();
        if (hyphen >= 0 && dots != 2) {
            throw new IllegalArgumentException("a pre-release needs a complete version");
        }
        final String completed = switch ((int) dots) {
            case 0 -> core + ".0.0";
            case 1 -> core + ".0";
            default -> text;
        };
        return SemanticVersion.parse(completed);
    }

    /**
     * The relation a comparator requires between a version and its bound.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Operator {

        /**
         * At least the bound: {@code >=}.
         */
        AT_LEAST(">="),

        /**
         * At most the bound: {@code <=}.
         */
        AT_MOST("<="),

        /**
         * Above the bound: {@code >}.
         */
        ABOVE(">"),

        /**
         * Below the bound: {@code <}.
         */
        BELOW("<"),

        /**
         * Equal to the bound: {@code =} or no operator.
         */
        EQUAL("=");

        /**
         * The operators in the order they are tried, two-character symbols first so {@code >=} is not read as
         * {@code >}.
         */
        static final List<Operator> BY_SYMBOL_LENGTH = List.of(AT_LEAST, AT_MOST, ABOVE, BELOW, EQUAL);

        /**
         * The symbol in range texts.
         */
        @NotNull
        private final String symbol;

        /**
         * Creates an operator.
         *
         * @param symbol the symbol in range texts
         */
        Operator(@NotNull final String symbol) {
            this.symbol = symbol;
        }

        /**
         * Returns the symbol in range texts.
         *
         * @return the symbol
         */
        @NotNull
        String symbol() {
            return this.symbol;
        }
    }

    /**
     * One bound of a range.
     *
     * @param operator the relation to the bound
     * @param version  the bound
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Comparator(@NotNull Operator operator, @NotNull SemanticVersion version) {

        /**
         * Tells whether a version satisfies the bound, ignoring the pre-release rule.
         *
         * @param candidate the version to check
         * @return {@code true} if the relation holds
         */
        boolean test(@NotNull final SemanticVersion candidate) {
            final int comparison = candidate.compareTo(this.version);
            return switch (this.operator) {
                case AT_LEAST -> comparison >= 0;
                case AT_MOST -> comparison <= 0;
                case ABOVE -> comparison > 0;
                case BELOW -> comparison < 0;
                case EQUAL -> comparison == 0;
            };
        }
    }

    /**
     * Returns whether a text is a valid range, for validation without exceptions.
     *
     * @param text the text to check
     * @return {@code true} if {@link #parse(String)} would accept {@code text}, {@code false} otherwise, including for
     *         {@code null}
     */
    @Contract(value = "null -> false", pure = true)
    public static boolean isValid(@Nullable final String text) {
        if (text == null) {
            return false;
        }
        try {
            comparators(text);
            return true;
        } catch (final IllegalArgumentException exception) {
            return false;
        }
    }
}
