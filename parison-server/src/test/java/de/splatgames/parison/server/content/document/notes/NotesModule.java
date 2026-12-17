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

package de.splatgames.parison.server.content.document.notes;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.work.ProgressFacet;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * The test module {@code acme.notes} with one document type in data version 2.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NotesModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.notes");

    /**
     * The document type.
     */
    public static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * Creates the module.
     */
    public NotesModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
        module.document(NOTES).data(NotesData.CURRENT, new NotesData()).initial(Notes::empty)
                .progress(NotesModule::progress);
    }

    /**
     * Reports one plain facet that counts the non-empty lines, and fails on purpose for notes with a line
     * {@code fail}, so tests can see that a failing progress function never blocks a change.
     *
     * @param notes the notes
     * @return the facet
     * @throws IllegalStateException if a line is {@code fail}
     */
    @NotNull
    private static List<ProgressFacet> progress(@NotNull final Notes notes) {
        if (notes.lines().contains("fail")) {
            throw new IllegalStateException("The notes progress fails on purpose");
        }
        return List.of(ProgressFacet.of("lines", (int) notes.lines().stream().filter(line -> !line.isEmpty())
                .count(), notes.lines().size()));
    }
}
