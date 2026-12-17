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

package de.splatgames.parison.translation.agent;

import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.agent.tool.Tables;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.format.CsvFormat;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The tables as CSV, {@link TranslationAgents#TABLE_CSV}: one resource per table the caller may read, written as the
 * CSV export writes it without contributed columns, one row per string and one column per language.
 *
 * <p>The provider keeps nothing between calls: a table the caller may no longer read is gone from the list, and
 * reading it fails as for a table that never existed.
 *
 * <p>The provider is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TableCsv implements ResourceProvider {

    /**
     * The name of the template's variable.
     */
    @NotNull
    private static final String TABLE = "table";

    /**
     * The format that writes the CSV.
     */
    @NotNull
    private final CsvFormat format = new CsvFormat();

    /**
     * Creates the provider.
     */
    public TableCsv() {
        // Stateless.
    }

    /**
     * Lists one resource per table the caller may read, by name.
     *
     * @param call what the caller may read
     * @return the resources
     */
    @NotNull
    @Override
    public List<ResourceEntry> list(@NotNull final ResourceCall call) {
        return call.listed(TranslationModule.TABLE).stream()
                .sorted(Comparator.comparing((ListedDocument table) -> table.name().toLowerCase(Locale.ROOT))
                        .thenComparing(ListedDocument::id))
                .map(table -> new ResourceEntry(TranslationAgents.TABLE_CSV.uri(call.project(), Map.of(TABLE,
                        table.id())), table.name(), null, "text/csv"))
                .toList();
    }

    /**
     * Writes one table as CSV.
     *
     * @param call      what the caller may read
     * @param variables the table's id
     * @return the CSV text
     * @throws ToolFailure if the caller may read no table of that id
     */
    @NotNull
    @Override
    public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
            throws ToolFailure {
        final TranslationTable table = Tables.one(call.documents(), variables.getOrDefault(TABLE, "")).content();
        return ResourceContent.text(this.format.write(table).text(CsvFormat.FILE), "text/csv");
    }
}
