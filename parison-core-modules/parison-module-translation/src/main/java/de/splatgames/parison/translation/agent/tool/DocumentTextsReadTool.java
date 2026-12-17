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
package de.splatgames.parison.translation.agent.tool;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.translation.api.agent.FindDocumentTexts;
import de.splatgames.parison.translation.api.agent.FoundDocumentTexts;
import de.splatgames.parison.translation.api.agent.FoundStrings;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Lists the translation rows one document owns: a character's name and description, a dialog's lines and answers, a
 * scene's texts. Each row names its slot, which the core tool {@code document_texts_change} writes the source text
 * of, and its table and entry, which {@code translations_add} and {@code translations_change} fill the other
 * languages of.
 *
 * <p>Only rows of tables the agent may read are listed, and a row whose owner the agent may not read is not part of
 * a table it reads. A row set aside because its slot is gone is left out; a row of a trashed owner is listed and
 * marked.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DocumentTextsReadTool implements ToolProvider<FindDocumentTexts, FoundDocumentTexts> {

    /**
     * Creates the tool.
     */
    public DocumentTextsReadTool() {
        // Stateless.
    }

    /**
     * Lists the rows the document owns.
     *
     * @param call the call
     * @return the rows
     * @throws ToolFailure if the document id is malformed
     */
    @NotNull
    @Override
    public ToolResult<FoundDocumentTexts> call(@NotNull final ToolCall<FindDocumentTexts> call) throws ToolFailure {
        final FindDocumentTexts input = call.input();
        final DocumentRef document;
        try {
            document = DocumentRef.of(input.document());
        } catch (final IllegalArgumentException malformed) {
            throw new ToolFailure("The document id " + input.document() + " is not one documents_read lists");
        }
        final List<FoundDocumentTexts.OwnedRow> rows = new ArrayList<>();
        for (final ProjectDocument<TranslationTable> found : Tables.all(call.documents())) {
            final TranslationTable table = found.content();
            for (final TranslationTable.Entry entry : table.entries()) {
                final Optional<TranslationTable.Owner> owner = entry.owner()
                        .filter(candidate -> candidate.ref().document().equals(document));
                if (owner.isEmpty() || owner.get().aside().contains(AsideReason.SLOT_GONE)) {
                    continue;
                }
                final List<FoundStrings.Text> translations = new ArrayList<>();
                for (final String language : table.locales()) {
                    if (!language.equals(table.sourceLocale())
                            && (input.languages().isEmpty() || input.languages().contains(language))) {
                        translations.add(FindStringsTool.text(table, entry, language));
                    }
                }
                final TranslationTable.Text source = entry.texts().get(table.sourceLocale());
                rows.add(new FoundDocumentTexts.OwnedRow(owner.get().ref().slot(), found.id(), entry.id(),
                        entry.key(), table.sourceLocale(), Optional.ofNullable(source)
                        .map(TranslationTable.Text::text), owner.get().aside().contains(AsideReason.OWNER_TRASHED),
                        translations));
            }
        }
        return ToolResult.of(new FoundDocumentTexts(document.id(), rows));
    }
}
