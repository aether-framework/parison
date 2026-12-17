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
 * The Map module's service: the maps a person may see, their locations, regions, cells, walkability, routes and
 * problems, as other modules ask for them through {@link de.splatgames.parison.map.api.Maps}.
 *
 * <p>{@link de.splatgames.parison.map.service.MapsService} answers the questions; it reads the map documents of one
 * call once per use and sees what the modules enabled in the project contribute through
 * {@link de.splatgames.parison.map.service.MapExtensions}. {@link de.splatgames.parison.map.service.MapGeometry}
 * knows which cells lie under pixels and objects for every orientation Tiled has,
 * {@link de.splatgames.parison.map.service.Walking} turns layers, collision shapes and contributed sources into
 * walkability and routes, and {@link de.splatgames.parison.map.service.MapChecks} finds a map's problems.
 *
 * <p>Nothing here keeps state between uses of the service: an instance belongs to the use that made it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.map.service.MapsService
 */
package de.splatgames.parison.map.service;
