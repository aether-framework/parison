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

package de.splatgames.parison.dialog.texts;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * The action that stores what people type into the lines and answers of a conversation.
 *
 * <p>A text is stored whatever became of its line meanwhile. If the line is gone, the text is set aside and is back as
 * soon as the line is, so nobody's words are lost. The browser's field for owned texts calls it with what is typed and
 * takes its answer as the proof that the server has the text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogTextActions {

    /**
     * Writes texts of a conversation in the project's own language, {@code core.dialog.write_texts}.
     */
    @NotNull
    public static final ActionRef<WriteTexts, OwnedTextResult> WRITE = ActionRef.of(DialogApi.ID, "write_texts", 1,
            WriteTexts.class, OwnedTextResult.class);

    /**
     * The name of the table the first typed text of a project makes.
     */
    @NotNull
    private static final String TABLE = "Dialogs";

    /**
     * Prevents instantiation; the class only has a constant and static methods.
     */
    private DialogTextActions() {
    }

    /**
     * Declares the action.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.action(WRITE, DialogTextActions::write)
                .title("Write the lines of a dialog")
                .intent(ToolIntent.CHANGE)
                .documents(DialogApi.TYPE)
                .writesTexts(DialogApi.TYPE, (dialog, extensions, slot) -> DialogTexts.of(DialogDocuments.of(dialog),
                        KnownNodes.of(extensions)).mayHold(slot), text -> new WriteTexts(text.document(),
                        List.of(new Typed(text.slot(), text.text(), text.shown()))));
    }

    /**
     * Stores the texts.
     *
     * @param call the call
     * @return the rows as they are now
     * @throws ActionFailure if there is no such conversation outside the trash, if the person may not change it, if a
     *                       name cannot be one of its texts, or if somebody else wrote the same text meanwhile; the
     *                       message quotes what was typed
     */
    @NotNull
    private static OwnedTextResult write(@NotNull final ActionCall<WriteTexts> call) throws ActionFailure {
        final WriteTexts input = call.input();
        final String typed = input.texts().stream().map(text -> "\"" + text.text() + "\"")
                .collect(Collectors.joining(", "));
        final DocumentRef dialog;
        final List<OwnedText.Slot> slots;
        try {
            dialog = DocumentRef.of(input.document());
            slots = input.texts().stream().map(Typed::slot).toList();
        } catch (final IllegalArgumentException invalid) {
            throw new ActionFailure(invalid.getMessage() + ". Your text: " + typed);
        }
        final Optional<ProjectDocument<Dialog>> found = call.find(DialogApi.TYPE, dialog);
        if (found.isEmpty()) {
            throw new ActionFailure("There is no such dialog outside the trash, so nothing was stored. Your text: "
                    + typed);
        }
        if (call.rights(dialog).filter(DocumentRights::mayChange).isEmpty()) {
            throw new ActionFailure("You may not change this dialog, so nothing was stored. Your text: " + typed);
        }
        if (slots.isEmpty()) {
            return new OwnedTextResult(List.of());
        }
        final String key = found.get().content().key();
        return call.actions().run(OwnedText.ACTION, OwnedText.write(dialog, DialogApi.ID,
                "dialog." + (key.isBlank() ? found.get().name() : key), slots).inTable(TABLE));
    }

    /**
     * The input of {@link #WRITE}, as the browser's field for owned texts sends it.
     *
     * @param document the id of the conversation
     * @param texts    the texts, each name at most once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WriteTexts(@NotNull @ToolField("The id of the dialog") String document,
                             @NotNull @ToolField("The texts to store") List<Typed> texts) {

        /**
         * Checks the components and copies the texts.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public WriteTexts {
            Objects.requireNonNull(document, "document");
            texts = List.copyOf(Objects.requireNonNull(texts, "texts"));
        }
    }

    /**
     * One text a person typed.
     *
     * @param name   the text's name: {@code n.<node>} for a line, {@code n.<node>.a.<answer>} for an answer,
     *               {@code n.<node>.x.<name>} for a text of another module's node
     * @param text   the text; an empty one clears it
     * @param shown  the text the person saw before typing; if another one is stored by now, nothing is written. Empty
     *               when the person saw none
     * @param copyOf the row of the project's translations the text was pasted from, whose translations come along as
     *               long as it still has the same text; empty for a typed text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Typed(@NotNull @ToolField("The text's name, n.<node id> for a line") String name,
                        @NotNull @ToolField("The text") String text,
                        @NotNull @ToolField("The text shown before") String shown,
                        @NotNull @ToolField("The row it was pasted from") Optional<Row> copyOf) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Typed {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(shown, "shown");
            Objects.requireNonNull(copyOf, "copyOf");
        }

        /**
         * Creates a typed text that was not pasted.
         *
         * @param name  the text's name
         * @param text  the text
         * @param shown the text the person saw before typing
         * @throws NullPointerException if an argument is {@code null}
         */
        public Typed(@NotNull final String name, @NotNull final String text, @NotNull final String shown) {
            this(name, text, shown, Optional.empty());
        }

        /**
         * Returns the text as Translation takes it.
         *
         * @return the slot
         * @throws IllegalArgumentException if the name is not one a text of a conversation can have
         */
        @NotNull
        OwnedText.Slot slot() {
            if (!this.name.startsWith("n.")) {
                throw new IllegalArgumentException("No text of a dialog is named \"" + this.name + "\"");
            }
            return new OwnedText.Slot(this.name, Optional.of(this.text), Optional.of(this.shown),
                    this.copyOf.map(Row::ref));
        }
    }

    /**
     * A row of the project's translations, as the browser names it.
     *
     * @param table the id of the translation table
     * @param entry the row's id within the table
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Row(@NotNull @ToolField("The id of the translation table") String table,
                      @NotNull @ToolField("The row's id in the table") String entry) {

        /**
         * Checks the components, so that a row that cannot name a string is refused with the request instead of
         * failing while the text is stored.
         *
         * @throws NullPointerException     if a component is {@code null}
         * @throws IllegalArgumentException if {@code entry} is not a stable id or {@code table} is no document id
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Row {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(entry, "entry");
            ref(table, entry);
        }

        /**
         * Returns the string this row names.
         *
         * @return the reference to the row's string
         */
        @NotNull
        StringRef ref() {
            return ref(this.table, this.entry);
        }

        /**
         * Names the string of a row.
         *
         * @param table the id of the translation table
         * @param entry the row's id within the table
         * @return the reference
         * @throws IllegalArgumentException if {@code entry} is not a stable id or {@code table} is no document id
         */
        @NotNull
        private static StringRef ref(@NotNull final String table, @NotNull final String entry) {
            return new StringRef(DocumentRef.of(table), entry);
        }
    }
}
