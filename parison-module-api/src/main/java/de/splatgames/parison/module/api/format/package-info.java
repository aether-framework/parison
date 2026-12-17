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
 * Turns module documents into the files of export formats, and back.
 *
 * <p>A module offers one {@link DocumentFormat} per format of a document type, for example CSV and YAML for a
 * translation table. A format writes a document into a {@link FileSet} and may read one back. The package also holds
 * the building blocks formats share: {@link de.splatgames.parison.module.api.format.text.CsvTable} for RFC 4180 tables
 * and {@link de.splatgames.parison.module.api.format.text.TreeText} for JSON and YAML text.
 *
 * <p>Another module can add a format to a document type it does not own; Parison keeps it as a
 * {@link ContributedFormat}. A project's export settings name one or more formats per document type, its own and
 * contributed ones alike, and an export writes each of them at its own path.
 *
 * <p>All types in the package are immutable and thread-safe, except builders, which are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentFormat
 */
package de.splatgames.parison.module.api.format;
