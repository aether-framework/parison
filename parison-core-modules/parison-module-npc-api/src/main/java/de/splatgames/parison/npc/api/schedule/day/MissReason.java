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

/**
 * Why a character does not get to a place it should go to.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum MissReason {

    /**
     * The stop's location does not exist, or lies on a map the person may not see.
     */
    PLACE_MISSING,

    /**
     * The stop's object still exists on its map, but it is no location any more: it lost its name, or the module that
     * makes its kind a location is switched off in the project.
     */
    NOT_A_PLACE,

    /**
     * No way leads from where the character is to the stop under the day's variant values, across maps included,
     * such as a gate closed in winter.
     */
    UNREACHABLE,

    /**
     * A way exists, but the character would not get there before the next game day starts.
     */
    TOO_FAR,

    /**
     * The character should stay at home, but none of its homes applies on the day, or the home's location is missing
     * or no location any more.
     */
    NO_HOME
}
