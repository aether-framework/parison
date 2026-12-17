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

package de.splatgames.parison.module.api.work;

import de.splatgames.parison.module.api.document.DocumentSpec;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IllformedLocaleException;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One measured part of a document's progress: how many of a number of items are done.
 *
 * <p>A module reports the progress of a document as a list of facets through
 * {@link DocumentSpec#progress(java.util.function.Function)}. Parison shows each facet as "{@code done} of
 * {@code total}", for example on the start page, where users see which documents still have work waiting. A facet
 * counts items the module chooses: finished quests, written dialogue lines, placed tiles, the entries of one language.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=progressFacets :
 * final List<ProgressFacet> facets = List.of(
 *         ProgressFacet.language("ja", 298, 340),
 *         ProgressFacet.of("dialogue", 12, 40));
 * }
 *
 * <h2>Breakdown by state</h2>
 * A facet can say more than "{@code done} of {@code total}": its {@link #breakdown() breakdown} counts the items in
 * each {@link ProgressState}, so Parison can show what is left (missing, in progress, needs attention, has a problem)
 * and not only how much. The factories {@link #language(String, Map)} and {@link #of(String, Map)} take the
 * breakdown and derive {@code done} and {@code total} from it, so the numbers cannot disagree:
 * {@snippet lang=java id=progressBreakdownFacet :
 * final ProgressFacet german = ProgressFacet.language("de", Map.of(
 *         ProgressState.DONE, 280,
 *         ProgressState.IN_PROGRESS, 12,
 *         ProgressState.MISSING, 48));
 * }
 * A facet made with the four-component constructor, with {@link #language(String, int, int)} or with
 * {@link #of(String, int, int)} has no breakdown ({@link #hasBreakdown()} is {@code false}); it is stored and shown
 * as before.
 *
 * <h2>Kinds</h2>
 * <ul>
 *   <li>{@link Kind#LANGUAGE}, made by {@link #language(String, int, int)}: the id is a BCP 47 language tag such as
 *       {@code ja}, {@code pt-BR} or {@code zh-Hant-TW}. The web interface shows the name of the language in the
 *       user's own interface language, for example "Japanisch" for {@code ja} to a German user, so the module does
 *       not translate anything.</li>
 *   <li>{@link Kind#PLAIN}, made by {@link #of(String, int, int)}: the id is shown exactly as written, so it should
 *       be a short word users understand, such as {@code dialogue}.</li>
 * </ul>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@code done} and {@code total} are not negative and {@code done} is at most {@code total}. A facet with
 *       {@code total} 0 is allowed: it has nothing to do and counts as complete.</li>
 *   <li>A language id is a well-formed BCP 47 tag by {@link #isLanguageTag(String)}; it is kept as written, not
 *       normalized.</li>
 *   <li>A plain id is not blank, has at most {@value #MAX_ID_LENGTH} characters and no control characters such as
 *       line breaks.</li>
 *   <li>A breakdown has no negative count. Its counts add up to {@code total}, and its {@link ProgressState#DONE}
 *       count is {@code done}; a facet that reports a breakdown therefore reports it completely. States with a count
 *       of 0 are left out of {@link #breakdown()}, and an empty map means "no breakdown".</li>
 * </ul>
 * The constructor and the factories reject a facet that breaks a rule with an {@link IllegalArgumentException} whose
 * message names the rule and the facet.
 *
 * <p>Instances are immutable and thread-safe. Two facets are equal when kind, id and both counts are equal.
 *
 * @param kind  how the id is shown
 * @param id    the language tag or the plain name of the facet
 * @param done  how many items are done, at least 0 and at most {@code total}
 * @param total how many items there are, at least 0
 * @param breakdown how many items are in each state; empty if the module reports none, otherwise the counts add up
 *                  to {@code total} and the {@link ProgressState#DONE} count equals {@code done}; copied, without
 *                  zero counts, in the order of {@link ProgressState}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentSpec#progress(java.util.function.Function)
 */
public record ProgressFacet(@NotNull Kind kind,
                            @NotNull String id,
                            @Range(from = 0, to = Integer.MAX_VALUE) int done,
                            @Range(from = 0, to = Integer.MAX_VALUE) int total,
                            @NotNull @Unmodifiable Map<ProgressState, Integer> breakdown) {

    /**
     * The maximum number of characters of an id.
     */
    public static final int MAX_ID_LENGTH = 64;

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code kind}, {@code id} or {@code breakdown} is {@code null}, or the
     *                              breakdown has a {@code null} key or count
     * @throws IllegalArgumentException if a count is negative, {@code done} exceeds {@code total}, the id breaks
     *                                  the rule of its kind described on {@link ProgressFacet}, or a breakdown does
     *                                  not add up to {@code total} or disagrees with {@code done}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProgressFacet {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        if (id.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException("The progress facet id \"" + id.substring(0, MAX_ID_LENGTH)
                    + "...\" has " + id.length() + " characters; the maximum is " + MAX_ID_LENGTH);
        }
        if (kind == Kind.LANGUAGE && !isLanguageTag(id)) {
            throw new IllegalArgumentException("The language progress facet id \"" + id + "\" is not a well-formed "
                    + "BCP 47 language tag; use a tag such as en, ja, pt-BR or zh-Hant-TW, or ProgressFacet.of(...) "
                    + "for a facet that is not a language");
        }
        if (id.isBlank()) {
            throw new IllegalArgumentException("A progress facet id must not be blank");
        }
        if (id.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("The progress facet id \"" + id.strip() + "\" contains a control "
                    + "character such as a line break; use a short single-line name");
        }
        if (done < 0 || total < 0) {
            throw new IllegalArgumentException("The progress facet " + id + " has negative counts (" + done + " of "
                    + total + "); count from 0");
        }
        if (done > total) {
            throw new IllegalArgumentException("The progress facet " + id + " has more done than total items ("
                    + done + " of " + total + ")");
        }
        breakdown = checkedBreakdown(id, done, total, breakdown);
    }

    /**
     * Creates a facet without a breakdown.
     *
     * @param kind  how the id is shown
     * @param id    the language tag or the plain name of the facet
     * @param done  how many items are done, at least 0 and at most {@code total}
     * @param total how many items there are, at least 0
     * @throws NullPointerException if {@code kind} or {@code id} is {@code null}
     * @throws IllegalArgumentException if a count is negative, {@code done} exceeds {@code total}, or the id breaks
     *                                  the rule of its kind described on {@link ProgressFacet}
     */
    public ProgressFacet(@NotNull final Kind kind,
                         @NotNull final String id,
                         final int done,
                         final int total) {
        this(kind, id, done, total, Map.of());
    }

    /**
     * Returns a facet for one language, whose name the web interface shows in the user's interface language.
     *
     * @param languageTag the BCP 47 language tag, for example {@code ja} or {@code pt-BR}
     * @param done        how many items are done in that language
     * @param total       how many items there are
     * @return the facet
     * @throws NullPointerException if {@code languageTag} is {@code null}
     * @throws IllegalArgumentException if the tag is not well-formed, a count is negative or {@code done} exceeds
     *                                  {@code total}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ProgressFacet language(@NotNull final String languageTag, final int done, final int total) {
        return new ProgressFacet(Kind.LANGUAGE, languageTag, done, total);
    }

    /**
     * Returns a facet for one language, counted by state.
     *
     * <p>{@code done} is the count of {@link ProgressState#DONE} and {@code total} is the sum of all counts.
     *
     * @param languageTag the BCP 47 language tag, for example {@code ja} or {@code pt-BR}
     * @param breakdown   how many items are in each state; states left out count as 0
     * @return the facet, whose {@link #breakdown()} holds the states with a count above 0
     * @throws NullPointerException if an argument is {@code null}, or {@code breakdown} has a {@code null} key or
     *                              count
     * @throws IllegalArgumentException if the tag is not well-formed, or a count is negative
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ProgressFacet language(@NotNull final String languageTag,
                                         @NotNull final Map<ProgressState, Integer> breakdown) {
        return fromBreakdown(Kind.LANGUAGE, languageTag, breakdown);
    }

    /**
     * Returns a facet whose id is shown as written, counted by state.
     *
     * <p>{@code done} is the count of {@link ProgressState#DONE} and {@code total} is the sum of all counts.
     *
     * @param id        the name users see, for example {@code dialogue}
     * @param breakdown how many items are in each state; states left out count as 0
     * @return the facet, whose {@link #breakdown()} holds the states with a count above 0
     * @throws NullPointerException if an argument is {@code null}, or {@code breakdown} has a {@code null} key or
     *                              count
     * @throws IllegalArgumentException if the id is blank, too long or has a control character, or a count is
     *                                  negative
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ProgressFacet of(@NotNull final String id, @NotNull final Map<ProgressState, Integer> breakdown) {
        return fromBreakdown(Kind.PLAIN, id, breakdown);
    }

    /**
     * Builds a facet whose counts come from a breakdown.
     *
     * @param kind      how the id is shown
     * @param id        the id
     * @param breakdown the counts by state
     * @return the facet
     */
    @NotNull
    private static ProgressFacet fromBreakdown(@NotNull final Kind kind,
                                               @NotNull final String id,
                                               @NotNull final Map<ProgressState, Integer> breakdown) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(breakdown, "breakdown");
        long total = 0;
        int done = 0;
        for (final Map.Entry<ProgressState, Integer> entry : breakdown.entrySet()) {
            final ProgressState state = Objects.requireNonNull(entry.getKey(), "breakdown state");
            final int count = Objects.requireNonNull(entry.getValue(), "breakdown count");
            if (count < 0) {
                throw new IllegalArgumentException("The progress facet " + id + " has a negative count (" + count
                        + ") for " + state + "; count from 0");
            }
            total += count;
            if (state == ProgressState.DONE) {
                done = count;
            }
        }
        if (total > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("The progress facet " + id + " counts more than "
                    + Integer.MAX_VALUE + " items");
        }
        return new ProgressFacet(kind, id, done, (int) total, breakdown);
    }

    /**
     * Checks a breakdown and returns its normal form.
     *
     * @param id        the facet id, for the messages
     * @param done      the done count of the facet
     * @param total     the total count of the facet
     * @param breakdown the breakdown to check
     * @return an unmodifiable copy in the order of {@link ProgressState} without zero counts
     */
    @NotNull
    private static Map<ProgressState, Integer> checkedBreakdown(@NotNull final String id,
                                                               final int done,
                                                               final int total,
                                                               @NotNull final Map<ProgressState, Integer> breakdown) {
        Objects.requireNonNull(breakdown, "breakdown");
        final EnumMap<ProgressState, Integer> copy = new EnumMap<>(ProgressState.class);
        long sum = 0;
        for (final Map.Entry<ProgressState, Integer> entry : breakdown.entrySet()) {
            final ProgressState state = Objects.requireNonNull(entry.getKey(), "breakdown state");
            final int count = Objects.requireNonNull(entry.getValue(), "breakdown count");
            if (count < 0) {
                throw new IllegalArgumentException("The progress facet " + id + " has a negative count (" + count
                        + ") for " + state + "; count from 0");
            }
            if (count > 0) {
                copy.put(state, count);
                sum += count;
            }
        }
        if (copy.isEmpty()) {
            return Map.of();
        }
        if (sum != total) {
            throw new IllegalArgumentException("The progress facet " + id + " has a breakdown of " + sum
                    + " items, but " + total + " in total; the counts of all states must add up to the total");
        }
        final int breakdownDone = copy.getOrDefault(ProgressState.DONE, 0);
        if (breakdownDone != done) {
            throw new IllegalArgumentException("The progress facet " + id + " has " + done + " done, but its "
                    + "breakdown counts " + breakdownDone + " as DONE; the two must be equal");
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Returns a facet whose id is shown as written.
     *
     * @param id    the name users see, for example {@code dialogue}
     * @param done  how many items are done
     * @param total how many items there are
     * @return the facet
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if the id is blank, too long or has a control character, a count is
     *                                  negative or {@code done} exceeds {@code total}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ProgressFacet of(@NotNull final String id, final int done, final int total) {
        return new ProgressFacet(Kind.PLAIN, id, done, total);
    }

    /**
     * Tells whether a text is a well-formed BCP 47 language tag, the rule for the id of a language facet.
     *
     * <p>Well-formed means the syntax of BCP 47 as {@link Locale.Builder#setLanguageTag(String)} checks it: a
     * language subtag, then optional script, region, variant, extension and private-use subtags in their order, for
     * example {@code en}, {@code pt-BR} or {@code zh-Hant-TW}. Case does not matter. The tag does not have to name a
     * language that exists. A module that holds language codes users typed checks them with this method and falls
     * back to {@link #of(String, int, int)} for one that is not a tag.
     *
     * @param text the text to check
     * @return {@code true} if {@code text} is a well-formed language tag
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public static boolean isLanguageTag(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return false;
        }
        try {
            new Locale.Builder().setLanguageTag(text);
            return true;
        } catch (final IllformedLocaleException exception) {
            return false;
        }
    }

    /**
     * Tells whether the facet counts its items by state.
     *
     * @return {@code true} if {@link #breakdown()} is not empty
     */
    public boolean hasBreakdown() {
        return !this.breakdown.isEmpty();
    }

    /**
     * Returns how many items are in a state.
     *
     * @param state the state
     * @return the count; 0 for a state the breakdown does not list, and always 0 for a facet without breakdown
     * @throws NullPointerException if {@code state} is {@code null}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int count(@NotNull final ProgressState state) {
        Objects.requireNonNull(state, "state");
        return this.breakdown.getOrDefault(state, 0);
    }

    /**
     * Tells whether every item of the facet is done.
     *
     * @return {@code true} if {@code done} equals {@code total}, including a facet with nothing to do
     */
    public boolean complete() {
        return this.done == this.total;
    }

    /**
     * How the id of a facet is shown.
     *
     * <p>The set of kinds may grow; code that shows facets treats an unknown kind like {@link #PLAIN}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * The id is a BCP 47 language tag, shown as the name of the language in the user's interface language.
         */
        LANGUAGE,

        /**
         * The id is shown exactly as written.
         */
        PLAIN
    }
}
