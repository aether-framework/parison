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

package de.splatgames.parison.story.point;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.story.api.point.PointContent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The places of story points in their order, computed the way the story board computes them: a point's place is a rank,
 * a short text that sorts between its neighbors, so a move writes one rank and leaves every other point as it is.
 * Points with the same rank are put apart first when something comes between them, and ranks that grew too long are
 * spread out again, as the board does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PointRanks {

    /**
     * The digits of a rank, in their order.
     */
    @NotNull
    static final String DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    /**
     * Sorts points into the order the board shows: by rank, then by id.
     */
    @NotNull
    static final Comparator<Ranked> ORDER = Comparator.comparing(Ranked::rank).thenComparing(Ranked::id);

    /**
     * There are no instances.
     */
    private PointRanks() {
    }

    /**
     * A point with its rank.
     *
     * @param id   the id of the point
     * @param rank its rank
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Ranked(@NotNull String id, @NotNull String rank) {
    }

    /**
     * Returns the points in the order the board shows them.
     *
     * @param points the points
     * @return them with their ranks, in order
     */
    @NotNull
    @Unmodifiable
    static List<Ranked> order(@NotNull final List<ProjectDocument<PointContent>> points) {
        return points.stream().map(point -> new Ranked(point.id(), point.content().rank())).sorted(ORDER).toList();
    }

    /**
     * Returns a rank after the one given.
     *
     * @param rank the rank
     * @return a rank that sorts after it
     */
    @NotNull
    static String after(@NotNull final String rank) {
        for (int at = 0; at < rank.length(); at++) {
            final int digit = DIGITS.indexOf(rank.charAt(at));
            if (digit >= 0 && digit < DIGITS.length() - 1) {
                return rank.substring(0, at) + DIGITS.charAt(digit + 1);
            }
        }
        return rank + "1";
    }

    /**
     * Returns a rank before the one given.
     *
     * @param rank the rank
     * @return a rank that sorts before it
     * @throws IllegalArgumentException if no rank sorts before it
     */
    @NotNull
    static String before(@NotNull final String rank) {
        int at = 0;
        while (at < rank.length() && rank.charAt(at) == '0') {
            at++;
        }
        if (at == rank.length()) {
            throw new IllegalArgumentException("No rank sorts before " + rank);
        }
        final int digit = Math.max(0, DIGITS.indexOf(rank.charAt(at)));
        return digit > 1 ? rank.substring(0, at) + DIGITS.charAt(digit - 1) : rank.substring(0, at) + "0z";
    }

    /**
     * Returns a rank between two ranks.
     *
     * @param before the rank it comes after, or {@code null} for none
     * @param after  the rank it comes before, or {@code null} for none
     * @return a rank strictly between them
     * @throws IllegalArgumentException if {@code before} does not sort before {@code after}
     */
    @NotNull
    static String between(@Nullable final String before, @Nullable final String after) {
        if (before == null && after == null) {
            return PointContent.FIRST_RANK;
        }
        if (before == null) {
            return before(after);
        }
        if (after == null) {
            return after(before);
        }
        if (before.compareTo(after) >= 0) {
            throw new IllegalArgumentException(before + " does not sort before " + after);
        }
        final StringBuilder rank = new StringBuilder();
        boolean bounded = true;
        for (int at = 0; ; at++) {
            if (bounded && at >= after.length()) {
                throw new IllegalArgumentException("No rank lies between " + before + " and " + after);
            }
            final int low = digitAt(before, at);
            final int high = bounded ? digitAt(after, at) : DIGITS.length();
            if (high - low > 1) {
                return rank.append(DIGITS.charAt((low + high) >> 1)).toString();
            }
            rank.append(DIGITS.charAt(low));
            if (high != low) {
                bounded = false;
            }
        }
    }

    /**
     * Returns ranks that lie in order between two ranks, split around the middle rank as the story editor splits them:
     * the larger half before it, so both give the same points the same ranks.
     *
     * @param before the rank they come after, or {@code null}
     * @param after  the rank they come before, or {@code null}
     * @param count  how many ranks
     * @return the ranks in order
     */
    @NotNull
    @Unmodifiable
    static List<String> between(@Nullable final String before, @Nullable final String after, final int count) {
        if (count <= 0) {
            return List.of();
        }
        final String middle = between(before, after);
        final int half = count >> 1;
        final List<String> ranks = new ArrayList<>(between(before, middle, half));
        ranks.add(middle);
        ranks.addAll(between(middle, after, count - 1 - half));
        return List.copyOf(ranks);
    }

    /**
     * Returns the ranks that put new points at a spot of the order, and the ranks that points around it must take so
     * the new ones fit: points that share the rank before the spot are spread out, and when any rank grows too long,
     * every point gets a fresh rank.
     *
     * @param order the points in their order, without the ones placed
     * @param index the spot, 0 for the first
     * @param count how many points come there
     * @return the ranks of the points placed, in order, and the new ranks of points already there
     */
    @NotNull
    static Placed place(@NotNull final List<Ranked> order, final int index, final int count) {
        final int at = Math.max(0, Math.min(index, order.size()));
        final String before = at > 0 ? order.get(at - 1).rank() : null;
        final String after = at < order.size() ? order.get(at).rank() : null;
        final Map<String, String> moved = new LinkedHashMap<>();
        List<String> ranks = List.of();
        boolean full = false;
        try {
            if (before == null || after == null || before.compareTo(after) < 0) {
                ranks = between(before, after, count);
            } else {
                ranks = spread(order, at, before, count, moved);
            }
        } catch (final IllegalArgumentException crowded) {
            full = true;
        }
        final boolean tooLong = full || ranks.stream().anyMatch(rank -> rank.length() > PointContent.MAX_RANK_LENGTH)
                || moved.values().stream().anyMatch(rank -> rank.length() > PointContent.MAX_RANK_LENGTH);
        if (tooLong) {
            final List<String> fresh = between(null, null, order.size() + count);
            moved.clear();
            ranks = new ArrayList<>();
            for (int spot = 0; spot < order.size() + count; spot++) {
                if (spot >= at && spot < at + count) {
                    ranks.add(fresh.get(spot));
                } else {
                    final Ranked point = order.get(spot < at ? spot : spot - count);
                    if (!point.rank().equals(fresh.get(spot))) {
                        moved.put(point.id(), fresh.get(spot));
                    }
                }
            }
        }
        return new Placed(List.copyOf(ranks), Map.copyOf(moved));
    }

    /**
     * Places points after a run of points that share one rank, spreading that run out behind them.
     *
     * @param order  the points in their order
     * @param at     the spot
     * @param before the rank the run shares
     * @param count  how many points come there
     * @param moved  receives the new ranks of the run
     * @return the ranks of the points placed
     */
    @NotNull
    private static List<String> spread(@NotNull final List<Ranked> order, final int at, @NotNull final String before,
                                       final int count, @NotNull final Map<String, String> moved) {
        int ties = 0;
        while (at + ties < order.size() && order.get(at + ties).rank().equals(before)) {
            ties++;
        }
        final String beyond = at + ties < order.size() ? order.get(at + ties).rank() : null;
        final List<String> spread = between(before, beyond, count + ties);
        for (int tie = 0; tie < ties; tie++) {
            moved.put(order.get(at + tie).id(), spread.get(count + tie));
        }
        return spread.subList(0, count);
    }

    /**
     * What placing points gives.
     *
     * @param ranks the ranks of the points placed, in order
     * @param moved the new ranks of points already there, by id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Placed(@NotNull @Unmodifiable List<String> ranks, @NotNull @Unmodifiable Map<String, String> moved) {
    }

    /**
     * Returns the digit at a spot of a rank, 0 beyond its end.
     *
     * @param rank the rank
     * @param at   the spot
     * @return the digit
     */
    private static int digitAt(@NotNull final String rank, final int at) {
        return at < rank.length() ? Math.max(0, DIGITS.indexOf(rank.charAt(at))) : 0;
    }
}
