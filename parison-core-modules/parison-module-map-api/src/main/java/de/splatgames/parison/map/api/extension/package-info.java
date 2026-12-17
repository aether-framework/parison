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
 * The types of the Map module's extension points: what other modules contribute to maps.
 *
 * <ul>
 *   <li>{@link ObjectKind}, to
 *       {@link de.splatgames.parison.map.api.MapApi#OBJECT_KINDS}: typed kinds of objects with an icon, shapes, a
 *       schema, a payload and a check;</li>
 *   <li>{@link PropertyContract}, to
 *       {@link de.splatgames.parison.map.api.MapApi#PROPERTY_CONTRACTS}: typed properties of maps, layers, tilesets and
 *       tiles;</li>
 *   <li>{@link LayerRole}, to
 *       {@link de.splatgames.parison.map.api.MapApi#LAYER_ROLES}: what a layer means to an engine;</li>
 *   <li>{@link TileDataKind}, to
 *       {@link de.splatgames.parison.map.api.MapApi#TILE_DATA}: typed data per tile;</li>
 *   <li>{@link MapCheck}, to
 *       {@link de.splatgames.parison.map.api.MapApi#CHECKS}: checks of whole maps;</li>
 *   <li>{@link WalkabilitySource}, to
 *       {@link de.splatgames.parison.map.api.MapApi#WALKABILITY}: cells a walker cannot enter.</li>
 * </ul>
 * The first four are described for the browser, which reads them through the SDK; checks and walkability run on the
 * server only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.map.api.MapApi
 */
package de.splatgames.parison.map.api.extension;
