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

package de.splatgames.parison.story.api.reading;

/**
 * How much of everything the story has.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param points      all points
 * @param ideas       the points that are an idea
 * @param drafted     the points that are drafted
 * @param agreed      the points that are agreed on
 * @param planned     the points something in the game is already planned for
 * @param slots       all slots
 * @param filledSlots the slots with an answer
 * @param laterSlots  the slots the author wants to be asked about later
 * @param openSlots   the slots nobody has answered yet
 * @param threads     all threads
 * @param people      the characters that are in a point or have an arc
 * @param arcs        all arcs, those without a character included
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Counts(int points,
                     int ideas,
                     int drafted,
                     int agreed,
                     int planned,
                     int slots,
                     int filledSlots,
                     int laterSlots,
                     int openSlots,
                     int threads,
                     int people,
                     int arcs) {
}
