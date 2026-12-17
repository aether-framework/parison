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

package de.splatgames.parison.module.api.parts;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * A document stored in parts for the tests: a title, cells by position and notes by name.
 *
 * @param title the title, in the head
 * @param cells the cells by position, parts of the kind {@link #CELLS}
 * @param notes the notes by name, parts of the kind {@link #NOTES}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Sheet(@NotNull String title, @NotNull Map<String, Cells> cells, @NotNull Map<String, Note> notes) {

    /**
     * The kind of the cell chunks.
     */
    static final PartKind<Cells> CELLS = PartKind.of("cells", Cells.class);

    /**
     * The kind of the notes.
     */
    static final PartKind<Note> NOTES = PartKind.of("notes", Note.class);

    /**
     * The declaration of the sheet's parts.
     */
    static final DocumentParts<Sheet, Head> PARTS = DocumentParts.of(Head.class, Sheet::split, Sheet::assemble)
            .withKind(CELLS).withKind(NOTES);

    /**
     * Splits a sheet.
     *
     * @param sheet the sheet
     * @return its head and parts
     */
    @NotNull
    static PartedContent<Head> split(@NotNull final Sheet sheet) {
        final PartedContent.Builder<Head> builder = PartedContent.builder(new Head(sheet.title()));
        sheet.cells().forEach((position, cells) -> builder.part(CELLS, CELLS.key(position), cells));
        sheet.notes().forEach((name, note) -> builder.part(NOTES, NOTES.key(name), note));
        return builder.build();
    }

    /**
     * Assembles a sheet.
     *
     * @param content the head and parts
     * @return the sheet
     */
    @NotNull
    static Sheet assemble(@NotNull final PartedContent<Head> content) {
        final Map<String, Cells> cells = new TreeMap<>();
        content.parts(CELLS).forEach((key, value) -> cells.put(key.value().substring("cells/".length()), value));
        final Map<String, Note> notes = new TreeMap<>();
        content.parts(NOTES).forEach((key, value) -> notes.put(key.value().substring("notes/".length()), value));
        return new Sheet(content.head().title(), Map.copyOf(cells), Map.copyOf(notes));
    }

    /**
     * The head of a sheet.
     *
     * @param title the title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Head(@NotNull String title) {
    }

    /**
     * A chunk of cells.
     *
     * @param values the cell values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Cells(@NotNull List<Integer> values) {
    }

    /**
     * A note.
     *
     * @param text the text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Note(@NotNull String text) {
    }
}
