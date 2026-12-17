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
 * Property schemas: the one model of typed properties on maps, used by object kinds, map and layer contracts, custom
 * tile data and a project's Tiled classes.
 *
 * <p>{@link PropertySchema} holds {@link SchemaField}s of a {@link ValueType}, with units, ranges, steps, patterns,
 * enum values, nested classes, list items, references and grammars ({@link ValueCodec}). A schema checks properties
 * without ever refusing them, reads a Tiled class, gives a new object its defaults, and has a JSON form the browser
 * reads, so the inspector shows the same fields the server checks. {@link PropertyFields} shows a schema as the
 * platform's {@link de.splatgames.parison.module.api.field.FieldSchema}, with each property's Tiled text as a core
 * value, for code that knows only core fields.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PropertySchema
 */
package de.splatgames.parison.map.api.schema;
