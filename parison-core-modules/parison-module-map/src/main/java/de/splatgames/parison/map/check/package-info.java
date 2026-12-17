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
 * The bridge from the Map module's own checks to the project's problems: each map's problems, as
 * {@link de.splatgames.parison.map.api.Maps#problems(String)} finds them with the contributed map checks, are reported
 * as problems of the map document, so the problems list of the project shows them beside those of every other module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.map.check.MapProblemCheck
 */
package de.splatgames.parison.map.check;
