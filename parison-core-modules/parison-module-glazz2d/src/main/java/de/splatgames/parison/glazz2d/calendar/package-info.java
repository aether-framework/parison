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

/**
 * Glazz2D on the World module: the engine's game calendar as a preset and its weather as a situation input and a
 * condition term.
 *
 * <p>{@link de.splatgames.parison.glazz2d.calendar.Glazz2dCalendar} holds the calendar (05:00 to 29:00, four seasons
 * of 28 days) and the variant bindings a Glazz2D project uses;
 * {@link de.splatgames.parison.glazz2d.calendar.WeatherTerm} holds the weather input and the term that reads it.
 * The types refer to the World module's API, so only the World integration loads them.
 *
 * <p>All types in the package are stateless or immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
package de.splatgames.parison.glazz2d.calendar;
