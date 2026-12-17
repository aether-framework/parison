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

package de.splatgames.parison.npc.api.schedule;

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.npc.api.schedule.day.Position;
import de.splatgames.parison.npc.api.schedule.day.Presence;
import de.splatgames.parison.npc.api.schedule.day.ScheduleDay;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.GameTime;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Simulates characters' schedules: which plan a character follows on a day, the way it walks between its stops across
 * maps, and where it is at a moment.
 *
 * <h2>Contract</h2>
 * A day is decided at its start. The world's situation at the first minute of the game day, with the assumptions laid
 * over it, decides the plan set (the first whose condition holds; a character with none applying stays at home), the
 * plan (the first of the set whose condition holds; with none the set's {@link NoPlanOutcome} applies) and the home
 * (the first whose condition holds). A condition that is unknown does not hold. A plan that reuses another takes its
 * stops, following reuse after reuse; a reuse that leads back to a plan already on the way, or to a plan that does not
 * exist, ends as a visible {@link de.splatgames.parison.npc.api.schedule.day.NoPlanReason}, never as a loop.
 *
 * <p>The character starts the day at its home, or at its first stop if it has none. For each stop it walks the
 * cheapest way under the day's variant values, the world's bindings applied (a gate closed in winter is closed all
 * winter day), crossing to other maps through passages. A {@link StopTime.LeaveAt} sets the departure, a
 * {@link StopTime.ArriveBy} the arrival, and the other follows from the way's length and the character's walk speed.
 * It never sets out before it has arrived: a departure the previous walk makes impossible moves to the arrival and
 * counts as late. A stop it cannot reach is a {@link de.splatgames.parison.npc.api.schedule.day.Miss}; it stays where
 * it is and goes on with the next stop. After its last stop it stays there until the next day starts.
 *
 * <h2>Walking time</h2>
 * A character walks {@code walkSpeed} cells per second ({@link #DEFAULT_WALK_SPEED} when it names none), and one game
 * minute lasts as many real seconds as the world's calendar says
 * ({@link Calendar#secondsPerGameMinute()}, {@link #SECONDS_PER_GAME_MINUTE}
 * when it states no rate). A walk of {@code cost} cells takes {@code ceil(cost / (walkSpeed * secondsPerGameMinute))}
 * game minutes; a passage counts as one cell.
 *
 * <h2>Thread safety</h2>
 * Implementations are safe to call from several threads. Answers are deterministic: the same documents, maps, world and
 * assumptions always give equal answers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface Schedules {

    /**
     * How many cells per second a character walks that names no walk speed.
     */
    double DEFAULT_WALK_SPEED = 2.0;

    /**
     * How many seconds one game minute lasts while a character walks when the world's calendar states no clock rate:
     * ten game minutes in seven seconds, the calendar's own default.
     */
    double SECONDS_PER_GAME_MINUTE = Calendar.DEFAULT_SECONDS_PER_MINUTE;

    /**
     * Simulates one character's day.
     *
     * @param character   the character
     * @param day         the game day
     * @param assumptions what differs from the world's start values
     * @return the day, or empty if there is no such character the caller may see
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Optional<ScheduleDay> day(@NotNull final CharacterRef character, final long day,
                              @NotNull final Assumptions assumptions);

    /**
     * Returns where a character is at a moment.
     *
     * <p>The moment belongs to the game day whose window it falls in: with a day from 05:00 to 29:00, 02:00 on the
     * clock is late on the day before. A moment between the end of one game day and the start of the next belongs to
     * the earlier day; the character stays where that day left it.
     *
     * @param character   the character
     * @param time        the moment
     * @param assumptions what differs from the world's start values
     * @return the position, or empty if there is no such character, it is not in the world then, or it should stay at
     *         home and has none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Optional<Position> placeAt(@NotNull final CharacterRef character, @NotNull final GameTime time,
                               @NotNull final Assumptions assumptions);

    /**
     * Returns the characters on a map at a moment, walking or staying.
     *
     * @param map         the map document
     * @param time        the moment, read as {@link #placeAt(CharacterRef, GameTime, Assumptions)} reads it
     * @param assumptions what differs from the world's start values
     * @return the characters on the map, in the order of the project's characters
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<Presence> presentOn(@NotNull final DocumentRef map, @NotNull final GameTime time,
                             @NotNull final Assumptions assumptions);
}
