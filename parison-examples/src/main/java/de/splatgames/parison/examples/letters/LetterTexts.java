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
package de.splatgames.parison.examples.letters;

import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.translation.api.owned.DocumentTexts;
import de.splatgames.parison.translation.api.owned.OwnedSlot;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The texts of a {@link Letter}: which ones it has, and the action that stores what a person typed.
 *
 * <p>The browser part shows Translation's field per paragraph, and the field hands every typed text to the action
 * {@link #WRITE}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LetterTexts {

    /**
     * The action that stores texts, {@code acme.letters.write_texts}.
     */
    @NotNull
    public static final ActionRef<WriteTexts, OwnedTextResult> WRITE = ActionRef.of(LettersModule.ID, "write_texts", 1,
            WriteTexts.class, OwnedTextResult.class);

    /**
     * Prevents instantiation; the class only has a constant and static methods.
     */
    private LetterTexts() {
    }

    // @start region="textsOfADocument"
    /**
     * Returns the texts of a letter, one per paragraph.
     *
     * @param letter the letter
     * @return the texts, in reading order
     */
    @NotNull
    static DocumentTexts of(@NotNull final Letter letter) {
        final DocumentTexts.Builder texts = DocumentTexts.builder();
        for (final Letter.Paragraph paragraph : letter.paragraphs()) {
            texts.slot(OwnedSlot.of("paragraph." + paragraph.id()).context(paragraph.hint()));
        }
        return texts.build();
    }
    // @end

    // @start region="writeOwnedTexts"
    /**
     * Stores typed texts.
     *
     * @param call the call, with the letter and the texts
     * @return the texts as they are stored now
     * @throws ActionFailure if somebody else wrote the same text meanwhile, or if the person may not write it; the
     *                       sentence quotes what was typed, and the field keeps it
     */
    @NotNull
    static OwnedTextResult write(@NotNull final ActionCall<WriteTexts> call) throws ActionFailure {
        final DocumentRef letter = DocumentRef.of(call.input().document());
        final List<OwnedText.Slot> slots = call.input().texts().stream()
                .map(typed -> new OwnedText.Slot(typed.name(), Optional.of(typed.text()),
                        Optional.of(typed.shown())))
                .toList();
        return call.actions().run(OwnedText.ACTION,
                OwnedText.write(letter, LettersModule.ID, "letter", slots).inTable("Letters"));
    }
    // @end

    /**
     * The input of {@link #WRITE}, as Translation's field hands it over: the document the texts belong to, and the
     * texts.
     *
     * @param document the letter's document id
     * @param texts    the typed texts, at least one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WriteTexts(@ToolField("The letter's document id") @NotNull String document,
                             @ToolField("The typed texts") @NotNull List<Typed> texts) {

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
     * One typed text, with the fields the browser's text field hands over.
     *
     * @param name  the text's name, {@code paragraph.<id>}
     * @param text  the typed text; an empty one clears it
     * @param shown the text the person saw before typing, so that a colleague's newer one is not written over
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Typed(@ToolField("The text's name") @NotNull String name,
                        @ToolField("The typed text") @NotNull String text,
                        @ToolField("The text shown before") @NotNull String shown) {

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
        }
    }
}
