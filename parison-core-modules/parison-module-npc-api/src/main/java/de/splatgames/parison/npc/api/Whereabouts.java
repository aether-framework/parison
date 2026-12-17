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

package de.splatgames.parison.npc.api;

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.Schedules;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.world.api.calendar.GameTime;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Where characters are at a moment of the game, by their homes and schedules, the service {@link NpcApi#WHEREABOUTS}.
 *
 * <p>Every answer covers only what the caller's person may see; something hidden from them is answered exactly as
 * something that does not exist.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * Whereabouts whereabouts = context.services().find(NpcApi.WHEREABOUTS).orElseThrow();
 * String text = switch (whereabouts.at(mira, new GameTime(12, 600), Assumptions.NONE)) {
 *     case Whereabout.Here here -> "Mira is on map " + here.position().map().id();
 *     case Whereabout.Nowhere nowhere -> "Nobody knows where Mira is: " + nowhere.reason();
 * };
 * }</pre>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A moment is read and a day simulated as {@link Schedules} describes: the day is decided at its start, and a
 *       time before the start of a game day belongs to the day before. A character that cannot get to a stop stays
 *       where it is, so it is still {@link Whereabout.Here}.</li>
 *   <li>The two methods agree: {@link #on} lists a character as present exactly when {@link #at} answers a position
 *       on that map, and as unknown with exactly the answer {@link #at} gives when that is
 *       {@link Whereabout.Nowhere}.</li>
 *   <li>The same documents, maps, world and assumptions always give equal answers.</li>
 * </ul>
 *
 * <p>Implementations are confined to the call that asked for the service.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface Whereabouts {

    /**
     * Returns where a character is at a moment, or why that is not known.
     *
     * @param character   the character
     * @param time        the moment, any day and minute
     * @param assumptions what differs from the world's start values, such as a flag that is set by then
     * @return the character's position, or the reason there is none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Whereabout at(@NotNull final CharacterRef character, @NotNull final GameTime time,
                  @NotNull final Assumptions assumptions);

    /**
     * Returns who is on a map at a moment, and which characters of the project have no known position then.
     *
     * @param map         the map document
     * @param time        the moment, any day and minute
     * @param assumptions what differs from the world's start values
     * @return the characters on the map and those whose position is not known; a map that is missing has
     *         {@link Attendance#mapFound()} {@code false}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Attendance on(@NotNull final DocumentRef map, @NotNull final GameTime time,
                  @NotNull final Assumptions assumptions);
}
