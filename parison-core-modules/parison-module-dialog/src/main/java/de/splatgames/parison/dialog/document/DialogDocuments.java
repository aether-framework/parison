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

package de.splatgames.parison.dialog.document;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.check.DialogCheck;
import de.splatgames.parison.dialog.export.DialogJsonFormat;
import de.splatgames.parison.dialog.export.ScreenplayFormat;
import de.splatgames.parison.module.api.ModuleSpec;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Declares the dialog documents, one per conversation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogDocuments {

    /**
     * The codec of the document type, whose Java type is the interface other modules read.
     */
    @NotNull
    private static final Codec<Dialog> CODEC = DialogDocument.CODEC.xmap(dialog -> dialog, DialogDocuments::of);

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private DialogDocuments() {
    }

    /**
     * Returns a conversation with its nodes, which the interface does not show.
     *
     * @param dialog the content of a document of {@link DialogApi#TYPE}
     * @return the same conversation
     * @throws IllegalArgumentException if it was not read by this module
     */
    @NotNull
    public static DialogDocument of(@NotNull final Dialog dialog) {
        if (dialog instanceof final DialogDocument document) {
            return document;
        }
        throw new IllegalArgumentException("Only the Dialogs module makes conversations, unlike "
                + dialog.getClass().getName());
    }

    /**
     * Reads what a node does, as a tool that adds or changes a node must before it stores it: a node the dialog
     * would only keep as unreadable is refused here instead.
     *
     * @param node the JSON of the node, as the dialog stores it
     * @return what it does
     * @throws NullPointerException     if {@code node} is {@code null}
     * @throws IllegalArgumentException if the node is no object, its kind is not known, or a field has another form;
     *                                  the message says which
     */
    @NotNull
    public static NodeBody readBody(@NotNull final JsonNode node) {
        return DocumentJson.readKnownBody(Objects.requireNonNull(node, "node"));
    }

    /**
     * Declares the dialog document.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.document(DialogApi.TYPE)
                .displayName("Dialog")
                .displayName("de", "Dialog")
                .displayName("ja", "会話")
                .description("A conversation with its answers, its conditions and what the game remembers")
                .description("de", "Ein Gespräch mit Antworten, Bedingungen und dem, was das Spiel sich merkt")
                .description("ja", "選択肢、条件、ゲームが記憶する内容を含む会話")
                .icon("messages-square")
                .codec(CODEC)
                .data(DialogData.CURRENT, new DialogData())
                .initial(DialogDocument::fresh)
                .findsReferences(DialogReferences::find)
                .check(new DialogCheck())
                .format(new DialogJsonFormat())
                .format(new ScreenplayFormat());
    }
}
