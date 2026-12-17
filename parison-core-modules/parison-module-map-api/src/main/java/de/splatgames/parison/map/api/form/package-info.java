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
 * How the elements of a map, tileset, world or project file were written in the file they came from, so that writing
 * them again gives the same bytes.
 *
 * <p>The records of {@link de.splatgames.parison.map.api} hold what a file means: typed values, references, ids. The
 * records of this package hold what a file says beyond that and only where it differs from how Tiled itself writes:
 * the order of attributes and JSON members, the text of numbers such as {@code 0.30}, attributes and elements a
 * reader does not know, white space, line endings. A record that came from a file Tiled wrote has none of it, and a
 * record created in Parison never has any; its file is written in Tiled's own form.
 *
 * <p>Modules that read maps can ignore this package. Code that changes a value need not touch it either: a kept text is
 * used only while the value it was read with is unchanged, see {@link KeptText}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceForm
 */
package de.splatgames.parison.map.api.form;
