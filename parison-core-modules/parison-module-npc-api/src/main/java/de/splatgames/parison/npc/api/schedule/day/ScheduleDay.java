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

package de.splatgames.parison.npc.api.schedule.day;

import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One character's simulated day: which plan it follows, where it stays and walks, and what it misses.
 *
 * <p>The spans follow each other without a gap: the first begins at {@code from}, each begins where the one before
 * ends, and the last, a visit, ends no earlier than {@code until}. Visits and walks take turns. A day without spans
 * keeps the character out of the world: it is absent, or it should stay at home and has none.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the character
 * @param day       the game day
 * @param from      the minute the game day starts, on the game day's axis
 * @param until     the minute the next game day starts, on this day's axis: {@code from + 1440}
 * @param values    the variant values the day's ways were found under
 * @param choice    the plan the character follows, or why none
 * @param spans     where it stays and walks, in time order
 * @param misses    the places it does not get to, in the order it tried
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ScheduleDay(@NotNull CharacterRef character,
                          long day,
                          int from,
                          int until,
                          @NotNull VariantValues values,
                          @NotNull PlanChoice choice,
                          @NotNull @Unmodifiable List<Span> spans,
                          @NotNull @Unmodifiable List<Miss> misses) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component, a span or a miss is {@code null}
     * @throws IllegalArgumentException if the day ends before it begins
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScheduleDay {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(choice, "choice");
        spans = List.copyOf(spans);
        misses = List.copyOf(misses);
        if (until < from) {
            throw new IllegalArgumentException("A day ends no earlier than it begins, unlike " + from + ".." + until);
        }
    }

    /**
     * Returns where the character is at a minute of the day.
     *
     * <p>While it walks, the cell is the one it has reached at that minute, moving at an even pace from the first
     * cell of the way to the last.
     *
     * @param minute the minute on the game day's axis
     * @return the position, or empty if the character is not in the world then or the minute lies outside the day's
     *         spans
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Position> positionAt(final int minute) {
        for (final Span span : this.spans) {
            if (minute < span.from() || minute >= span.until()) {
                continue;
            }
            return Optional.of(switch (span) {
                case Span.Visit visit -> new Position(visit.place().map(), visit.cell(), Optional.of(visit.place()),
                        visit.stop(), visit.facing(), visit.activity(), false);
                case Span.Walk walk -> walking(walk, minute);
            });
        }
        return Optional.empty();
    }

    /**
     * Returns where a walk has got to at a minute it covers.
     *
     * @param walk   the walk
     * @param minute a minute from its departure up to, not including, its arrival
     * @return the position on the way
     */
    @NotNull
    private static Position walking(@NotNull final Span.Walk walk, final int minute) {
        final List<DocumentRef> maps = new ArrayList<>();
        final List<CellPoint> cells = new ArrayList<>();
        for (final Stretch stretch : walk.stretches()) {
            for (final CellPoint cell : stretch.cells()) {
                maps.add(stretch.map());
                cells.add(cell);
            }
        }
        final long elapsed = (long) minute - walk.departure();
        final long length = (long) walk.arrival() - walk.departure();
        final int index = (int) Math.min(cells.size() - 1, elapsed * (cells.size() - 1) / Math.max(1, length));
        return new Position(maps.get(index), cells.get(index), Optional.empty(), Optional.of(walk.stop()),
                Optional.empty(), Optional.empty(), true);
    }
}
