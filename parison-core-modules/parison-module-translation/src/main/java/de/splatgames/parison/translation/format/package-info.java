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
 * The file formats of a translation table: {@link de.splatgames.parison.translation.format.CsvFormat}, one CSV table
 * for translators and spreadsheet tools, with the columns other modules contribute, and
 * {@link de.splatgames.parison.translation.format.YamlFormat}, one YAML file per locale as game engines and i18n
 * libraries read it.
 *
 * <p>Both formats export a table and read a file back into the current table, so a translator's file changes only
 * what it carries and keeps ids, drafts and approvals of everything else; both also recognize foreign files to bring
 * them in as a new table.
 *
 * <p>Both formats are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.translation.format;
