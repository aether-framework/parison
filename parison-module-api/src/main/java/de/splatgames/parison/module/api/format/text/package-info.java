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
 * Text building blocks that export formats share: {@link CsvTable} for comma-separated tables as RFC 4180 describes
 * them, and {@link TreeText} for JSON and YAML text.
 *
 * <p>A {@link de.splatgames.parison.module.api.format.DocumentFormat} uses them to write a document into files and to
 * read the files back, so every format that writes CSV, JSON or YAML writes it the same way.
 *
 * <p>The types in the package are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.module.api.format.DocumentFormat
 */
package de.splatgames.parison.module.api.format.text;
