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
 * The Translation module of Parison: translation tables, their data versions and their export formats.
 *
 * <p>The module is the reference module of Parison. It uses nothing but the module API, so it shows what every module
 * author has to write: a {@link de.splatgames.parison.translation.TranslationModule} that declares the module, a record
 * for the content ({@link de.splatgames.parison.translation.table.TranslationTable}), a data fixer bootstrap
 * ({@link de.splatgames.parison.translation.TranslationData}) and the formats
 * ({@link de.splatgames.parison.translation.format.CsvFormat},
 * {@link de.splatgames.parison.translation.format.YamlFormat}).
 *
 * <p>This package holds what declares and serves the module: the module itself, its data versions, its releases,
 * its strings and its work. Two sub-packages hold the rest:
 * <ul>
 *   <li>{@link de.splatgames.parison.translation.table}: the table, the state of its texts, their checks and their
 *       hashes;</li>
 *   <li>{@link de.splatgames.parison.translation.format}: the CSV and YAML formats that export a table and read it
 *       back.</li>
 * </ul>
 *
 * <p>It is also the reference for a module that others extend. Its extension points and the types they pass live in
 * its API package, {@link de.splatgames.parison.translation.api}, built as its own artifact and packed into the
 * module's jar; the module declares them, and {@link de.splatgames.parison.translation.format.CsvFormat} writes what
 * other modules contribute without naming any of them.
 *
 * <p>All types in the package are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.translation.TranslationModule
 */
package de.splatgames.parison.translation;
