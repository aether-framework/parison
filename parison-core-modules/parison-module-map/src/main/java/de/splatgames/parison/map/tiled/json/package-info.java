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
 * Tiled's JSON files, {@code .world} and {@code .tiled-project}: reading them into the Map module's records and
 * writing them back as Tiled writes them through Qt.
 *
 * <p>{@link de.splatgames.parison.map.tiled.json.QtJson} parses strict JSON and keeps the order of members and the
 * text of numbers, and writes Qt's layout; {@link de.splatgames.parison.map.tiled.json.JsonFields} reads an object's
 * members into a record and writes them back with what the file wrote beyond it.
 * {@link de.splatgames.parison.map.tiled.json.WorldJson} and {@link de.splatgames.parison.map.tiled.json.ProjectJson}
 * read and write the two files.
 *
 * <p>The classes are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.map.tiled.json.WorldJson
 */
package de.splatgames.parison.map.tiled.json;
