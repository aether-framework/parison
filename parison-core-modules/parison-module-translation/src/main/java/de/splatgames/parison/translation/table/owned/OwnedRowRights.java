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

package de.splatgames.parison.translation.table.owned;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.write.WriteDelegate;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Says who may write a table beyond those who may change it: whoever may change a document writes the source text and
 * the note of its rows, and has a row added for a new text of it.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OwnedRows#governedBy(TranslationTable, DocumentPath)
 * @see OwnedRows#addedBy(TranslationTable, DocumentPath)
 */
public final class OwnedRowRights implements WriteDelegate<TranslationTable> {

    /**
     * Creates the delegate.
     */
    public OwnedRowRights() {
        // Stateless.
    }

    /**
     * Returns the document whose rights govern a changed place, instead of the table's.
     *
     * @param content the table as the write would store it
     * @param place   the changed place
     * @return the owner whose rights govern the place, or empty if the table's do
     */
    @NotNull
    @Override
    public Optional<DocumentRef> governedBy(@NotNull final TranslationTable content,
                                            @NotNull final DocumentPath place) {
        return OwnedRows.governedBy(content, place);
    }

    /**
     * Returns the document whose rights let a writer add a row with all it holds, instead of the table's.
     *
     * @param content the table as the write would store it
     * @param element the place of the added element
     * @return the owner whose rights add the row, or empty if the table's do
     */
    @NotNull
    @Override
    public Optional<DocumentRef> addedBy(@NotNull final TranslationTable content,
                                         @NotNull final DocumentPath element) {
        return OwnedRows.addedBy(content, element);
    }
}
