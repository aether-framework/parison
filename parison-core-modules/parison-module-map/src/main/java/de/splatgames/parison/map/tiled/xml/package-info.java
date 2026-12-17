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
 * Tiled's XML files, TMX and TSX: reading them element by element into the Map module's records, and writing them
 * back the way Tiled does, or the way the file read did.
 *
 * <p>{@link de.splatgames.parison.map.tiled.xml.XmlIn} reads a file over the JDK's StAX with document type
 * declarations and external entities turned off, and records how it was written beyond what the records say: the order
 * and text of attributes, unknown attributes and elements, and white space.
 * {@link de.splatgames.parison.map.tiled.xml.XmlOut} writes Tiled's layout and puts that record back. Between them,
 * one class per part of a file: {@link de.splatgames.parison.map.tiled.xml.MapXml} for the whole map,
 * {@link de.splatgames.parison.map.tiled.xml.TilesetXml}, {@link de.splatgames.parison.map.tiled.xml.LayersXml},
 * {@link de.splatgames.parison.map.tiled.xml.ObjectsXml} and {@link de.splatgames.parison.map.tiled.xml.PropertiesXml},
 * each listing its attributes in Tiled's order as {@link de.splatgames.parison.map.tiled.xml.Attr}s, so writing and
 * the record of a file's differences can never disagree.
 *
 * <p>The classes are stateless and thread-safe; a reader or writer belongs to one file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.map.tiled.xml.MapXml
 */
package de.splatgames.parison.map.tiled.xml;
