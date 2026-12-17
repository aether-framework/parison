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
 * The objects of a map's object layers and of a tile's collision shapes.
 *
 * <p>{@link MapObject} is one object of any {@link ObjectShape}; a polygon or polyline holds {@link Point}s and a text
 * object a {@link TextStyle}. Objects live in a layer's object set under a stable id, and {@link OrderKeys} orders them
 * inside the layer without renumbering any.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapObject
 */
package de.splatgames.parison.map.api.object;
