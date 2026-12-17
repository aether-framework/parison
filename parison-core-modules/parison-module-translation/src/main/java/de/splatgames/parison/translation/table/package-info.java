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
 * The content of a translation document: the {@link de.splatgames.parison.translation.table.TranslationTable} with
 * its entries and texts, the {@link de.splatgames.parison.translation.table.TextState} every text is in, the
 * {@link de.splatgames.parison.translation.table.TranslationChecks} that find what is likely wrong with a
 * translation, and the {@link de.splatgames.parison.translation.table.TextHash} that ties a translation and an
 * approval to the text they were written against.
 *
 * <p>State is derived, never stored twice: a translation is outdated when its basis differs from the hash of the
 * current source text, and the checks are computed each time they are asked for. The formats of
 * {@link de.splatgames.parison.translation.format} read and write the table; the module's root package declares it.
 *
 * <p>All types in the package are immutable or stateless, and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.translation.table;
