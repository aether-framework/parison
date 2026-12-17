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
 * Custom properties and a project's custom types, as Tiled defines them.
 *
 * <p>A {@link Property} is one typed value of a map, layer, object, tileset, tile, wang set or wang color, kept in the
 * order its file wrote it. {@link ProjectTypes} is the content of a project's types document, the classes and enums of
 * a {@code .tiled-project} file: each {@link PropertyType} is a class with {@link TypeMember}s or an enum with values,
 * and properties name them.
 *
 * <p>The typed model that checks properties and drives the inspector is in
 * {@link de.splatgames.parison.map.api.schema}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Property
 */
package de.splatgames.parison.map.api.property;
