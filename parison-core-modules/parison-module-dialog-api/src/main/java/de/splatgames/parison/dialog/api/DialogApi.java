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
package de.splatgames.parison.dialog.api;

import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.api.document.DialogAnswer;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.StoredDocument;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.npc.api.speech.Participant;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The id, the document type and the extension point of the Dialogs module, for modules that read conversations or add
 * to them.
 *
 * <h2>Reading conversations</h2>
 * A module that starts a conversation keeps a {@link de.splatgames.parison.module.api.reference.DocumentRef} to it.
 * Wherever Parison hands a module a document of {@link #TYPE}, its content is a {@link Dialog}; of any
 * {@link StoredDocument}, {@link #answers(StoredDocument)} and {@link #speakers(StoredDocument)} read it.
 *
 * <h2>Adding a kind of node</h2>
 * The module declares Dialogs as a dependency, declares the data of its nodes as a payload, and contributes the kind
 * from its integration:
 *
 * {@snippet lang=java id=contributeSong :
 * module.dependsOn(DialogApi.ID, "^0.1")
 *         .payload(Song.TYPE.payload(), Song.TYPE.version(), DataFixers.none(Song.TYPE.version()),
 *                 Song.TYPE.codec())
 *         .integration(DialogApi.ID, () -> dialogs -> dialogs.contribute(DialogApi.NODE_KINDS, Song.kind()));
 * }
 *
 * <h2>Contract</h2>
 * The constants never change their meaning; one that has to change is added under a new name or major. Which kinds of
 * nodes there are is no part of this API: later versions and other modules add some, and what a {@link Dialog} answers
 * stays right.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogApi {

    /**
     * The id of the Dialogs module, {@code core.dialog}.
     *
     * <p>A module whose dependency is optional names it as {@code ModuleId.of("core.dialog")} instead, because
     * reading this constant loads this class, which is missing when Dialogs is not installed.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.dialog");

    /**
     * Conversations, {@code core.dialog:dialog}: one document per conversation.
     */
    @NotNull
    public static final DocumentType<Dialog> TYPE = DocumentType.of(ID, "dialog", Dialog.class);

    /**
     * Kinds of nodes, {@code core.dialog/nodes@1}: see {@link NodeKind}.
     */
    @NotNull
    public static final ExtensionPoint<NodeKind> NODE_KINDS = ExtensionPoint.of(ID, "nodes", 1, NodeKind.class);

    /**
     * The kinds of nodes that the enabled modules add to conversations, {@code core.dialog/kinds@1}.
     */
    @NotNull
    public static final ServiceRef<NodeKinds> KINDS = ServiceRef.of(ID, "kinds", 1, NodeKinds.class);

    /**
     * Not instantiable.
     */
    private DialogApi() {
    }

    /**
     * Returns what the player can answer in a stored document.
     *
     * @param document any document
     * @return the {@linkplain Dialog#answers() answers}; none if the document is no conversation
     * @throws NullPointerException if {@code document} is {@code null}
     * @throws RuntimeException     if the content cannot be read, as {@link StoredDocument#content(DocumentType)} says
     */
    @NotNull
    @Unmodifiable
    public static List<DialogAnswer> answers(@NotNull final StoredDocument document) {
        return document.content(TYPE).map(Dialog::answers).orElseGet(List::of);
    }

    /**
     * Returns who speaks in a stored document.
     *
     * @param document any document
     * @return the {@linkplain Dialog#speakers() speakers}; none if the document is no conversation
     * @throws NullPointerException if {@code document} is {@code null}
     * @throws RuntimeException     if the content cannot be read, as {@link StoredDocument#content(DocumentType)} says
     */
    @NotNull
    @Unmodifiable
    public static List<Participant> speakers(@NotNull final StoredDocument document) {
        return document.content(TYPE).map(Dialog::speakers).orElseGet(List::of);
    }
}
