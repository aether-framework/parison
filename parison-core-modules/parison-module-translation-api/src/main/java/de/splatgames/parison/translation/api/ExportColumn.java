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

package de.splatgames.parison.translation.api;

import de.splatgames.parison.module.api.format.FormatContext;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A column another module adds to the CSV export of translation tables, contributed to
 * {@link TranslationApi#EXPORT_COLUMNS}.
 *
 * <h2>Usage</h2>
 * A module that keeps the voice recordings of a game adds the file of each spoken line:
 * {@snippet lang=java id=exportColumn :
 * @NotNull
 * @Override
 * public String header() {
 *     return "voice-file";
 * }
 *
 * @NotNull
 * @Override
 * public Optional<String> value(@NotNull final EntryView entry, @NotNull final FormatContext context) {
 *     return entry.speaker().map(speaker -> "vo/" + speaker.toLowerCase(Locale.ROOT) + "/" + entry.key() + ".ogg");
 * }
 * }
 * and contributes it from its integration with Translation, see {@link TranslationApi}.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li><b>Which columns.</b> The export writes the columns of the modules enabled in the project of the table, and
 *       only when Parison exports with a context: a module turned off in the project, or an export without
 *       a project, writes none.</li>
 *   <li><b>Header.</b> {@link #header()} names the column within the contributing module. It has the form of an
 *       extension point name: 1 to {@value de.splatgames.parison.module.api.extension.ExtensionPoint#MAX_NAME_LENGTH}
 *       lower-case letters {@code a-z}, digits and single inner hyphens, starting with a letter. The file names the
 *       column {@code <module id>:<header>}, for example {@code acme.voices:voice-file}, so columns of different
 *       modules never clash with each other, with a locale or with Translation's own columns.</li>
 *   <li><b>Order.</b> The contributed columns follow Translation's own columns, ordered by the id of the
 *       contributing module and, within one module, in the order it contributed them.</li>
 *   <li><b>Values.</b> The export asks {@link #value(EntryView, FormatContext)} once per entry, in the table's order.
 *       An empty result is an empty cell. A value may hold any text, line breaks and quotes included; the CSV
 *       quotes it.</li>
 *   <li><b>Failure.</b> A column is written whole or not at all. When {@link #header()} or any
 *       {@link #value(EntryView, FormatContext)} throws a {@link RuntimeException} or a {@link LinkageError} or
 *       returns {@code null}, when the header breaks the rules above, or when the module already contributed a
 *       column with the same header, the export leaves the column out, lists it as skipped in its result and goes
 *       on with the next one. Other errors are not caught.</li>
 *   <li><b>Reading back.</b> Reading a CSV file back into a table ignores contributed columns: a translator's
 *       changes in them have no effect, and the column of a module that is no longer installed does no harm.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Exports may run at the same time, so an implementation must be thread-safe; a stateless one is. It must not keep
 * the context beyond the call.
 *
 * <h2>Performance</h2>
 * The export calls {@link #value(EntryView, FormatContext)} for every entry of every exported table. A column that
 * looks up the module's own documents through {@link FormatContext#project()} should read them once per table rather
 * than once per entry where the lookup is costly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationApi#EXPORT_COLUMNS
 * @see EntryView
 */
public interface ExportColumn {

    /**
     * Returns the name of the column within the contributing module.
     *
     * @return the name, for example {@code voice-file}; the file shows it as {@code <module id>:<name>}
     */
    @NotNull
    String header();

    /**
     * Returns the cell of one entry.
     *
     * @param entry   the entry
     * @param context the export's view of the project: the contributions of the modules enabled in it, and its
     *                documents, among them the contributing module's own
     * @return the text of the cell; empty for an empty cell
     */
    @NotNull
    Optional<String> value(@NotNull final EntryView entry, @NotNull final FormatContext context);
}
