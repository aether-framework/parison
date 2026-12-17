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

package de.splatgames.parison.world.api.settings;

/**
 * Where a map's variant dimension takes its value from in a situation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see VariantBinding
 */
public enum VariantSource {

    /**
     * The key of the season or month; a year without periods leaves the dimension at its base.
     */
    PERIOD,

    /**
     * The key of the weekday.
     */
    WEEKDAY,

    /**
     * The chosen value of a situation input, such as the weather; {@link VariantBinding#name()} is the input's id.
     */
    INPUT,

    /**
     * A flag, as {@code "on"} or {@code "off"}; {@link VariantBinding#name()} is the flag's stable id.
     */
    FLAG
}
