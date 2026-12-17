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
 * A tile map document: its head with everything but cells and objects, its variants, its editor settings, and the
 * anchor of comments on a map.
 *
 * <p>{@link TileMap} is the content of a map document; {@link MapHead} is its head part, which a client loads before
 * the cells and objects of the region it shows. {@link VariantDimension} and {@link VariantBinding} let a map vary
 * along dimensions such as the seasons, which Tiled does not know. {@link EditorSettings} keeps Tiled's editor
 * settings, and {@link CommentRegion} says where on a map a comment points.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TileMap
 */
package de.splatgames.parison.map.api.tilemap;
