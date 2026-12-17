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

/**
 * The direction a character faces while it stands at a stop.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Facing {

    /**
     * Up the map.
     */
    NORTH,

    /**
     * Right on the map.
     */
    EAST,

    /**
     * Down the map.
     */
    SOUTH,

    /**
     * Left on the map.
     */
    WEST
}
