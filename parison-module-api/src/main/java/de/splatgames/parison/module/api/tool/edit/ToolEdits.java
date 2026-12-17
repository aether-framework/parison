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

package de.splatgames.parison.module.api.tool.edit;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Collects the edits one tool call proposes; the tool returns them with its result and the host applies them.
 *
 * <p>A tool gets an empty collection from {@link ToolCall#edits()}, adds an edit for every change, and passes the
 * collection to {@link de.splatgames.parison.module.api.tool.ToolResult#of(Record, ToolEdits)}:
 * {@snippet lang=java id=collectToolEdits :
 * final ToolEdits edits = call.edits();
 * final DocumentPath text = DocumentPath.ROOT.property("terms").element("sword").property("translations")
 *         .property("ja");
 * edits.setText(glossary, text, null, "剣");
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Every edit that replaces or removes a value names the value the tool read there; see {@link Edit}. A tool
 *       passes on what it read, never what it assumes.</li>
 *   <li>The edits of one call are applied in the order they were added, all of them or none.</li>
 *   <li>A tool changes only documents of its own module.</li>
 *   <li>{@link #suggest()} asks the host to keep every edit of the call as a suggestion for a person to review, even
 *       where the agent's mode would store it. A tool cannot ask for the opposite: whether an edit is stored or
 *       waits is decided by the host for every edit.</li>
 *   <li>The methods reject {@code null} for every argument not marked {@code @Nullable}, and a value an edit's record
 *       rejects, right away.</li>
 * </ul>
 *
 * <p>Instances are confined to the call's thread. Parison implements the interface; a module's tests receive one from
 * {@link de.splatgames.parison.module.api.testing.ModuleTester#tool(de.splatgames.parison.module.api.tool.ToolRef)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Edit
 */
@ApiStatus.NonExtendable
public interface ToolEdits {

    /**
     * Sets or removes the value at a path of a document stored as one whole.
     *
     * @param document the document
     * @param path     the place of the value, not the root
     * @param base     the value the tool read there; {@code null} if there was none
     * @param value    the new value; {@code null} removes it
     * @return these edits
     * @throws NullPointerException     if {@code document} or {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root, or {@code base} and {@code value} are both
     *                                  {@code null}
     * @see Edit.PathEdit
     */
    @NotNull
    @Contract("_, _, _, _ -> this")
    ToolEdits set(@NotNull final DocumentRef document,
                  @NotNull final DocumentPath path,
                  @Nullable final JsonNode base,
                  @Nullable final JsonNode value);

    /**
     * Sets or removes a text at a path; the same as {@link #set} with JSON strings.
     *
     * @param document the document
     * @param path     the place of the text, not the root
     * @param base     the text the tool read there; {@code null} if there was none
     * @param value    the new text; {@code null} removes it
     * @return these edits
     * @throws NullPointerException     if {@code document} or {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root, or {@code base} and {@code value} are both
     *                                  {@code null}
     */
    @NotNull
    @Contract("_, _, _, _ -> this")
    ToolEdits setText(@NotNull final DocumentRef document,
                      @NotNull final DocumentPath path,
                      @Nullable final String base,
                      @Nullable final String value);

    /**
     * Returns the edits of the objects of one layer of an object set.
     *
     * @param document the document that holds the object set
     * @param kind     the object kind
     * @param layer    the layer
     * @return the object edits, which add to these edits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    ObjectEdits objects(@NotNull final DocumentRef document,
                        @NotNull final PartKind<? extends ObjectBucket<?>> kind,
                        @NotNull final String layer);

    /**
     * Returns the edits of the cells of one layer of a grid.
     *
     * @param document the document that holds the grid
     * @param kind     the grid kind
     * @param layer    the layer
     * @return the cell edits, which add to these edits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    CellEdits cells(@NotNull final DocumentRef document,
                    @NotNull final PartKind<GridChunk> kind,
                    @NotNull final String layer);

    /**
     * Creates a document of one of the module's types.
     *
     * @param type    the document type
     * @param folder  the id of the folder, or {@code null} for the top of the project
     * @param name    the document's name
     * @param content the content as JSON, in the type's current data version
     * @return these edits
     * @throws NullPointerException if {@code type}, {@code name} or {@code content} is {@code null}
     */
    @NotNull
    @Contract("_, _, _, _ -> this")
    ToolEdits createDocument(@NotNull final DocumentType<?> type,
                             @Nullable final String folder,
                             @NotNull final String name,
                             @NotNull final JsonNode content);

    /**
     * Creates a document of one of the module's types and returns the reference it will have.
     *
     * <p>As {@link #createDocument(DocumentType, String, String, JsonNode)}, for a tool or action that has to point
     * at the new document in the same call, such as from another document it changes: the id is chosen now, and the
     * document gets it when the edits are stored.
     *
     * @param type    the document type
     * @param folder  the id of the folder, or {@code null} for the top of the project
     * @param name    the document's name
     * @param content the content as JSON, in the type's current data version
     * @return the reference the new document will have
     * @throws NullPointerException if {@code type}, {@code name} or {@code content} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    DocumentRef createDocumentAs(@NotNull final DocumentType<?> type,
                                 @Nullable final String folder,
                                 @NotNull final String name,
                                 @NotNull final JsonNode content);

    /**
     * Creates a document under an id the caller chose, at most once: for a request that may arrive again because its
     * answer was lost.
     *
     * <p>If the host has ever known a document of that id, nothing happens, whatever became of the document: it may
     * have been changed, renamed, moved or deleted, or the person may not see it. The edit counts as stored either
     * way, so the answer does not tell which it was. Two requests that arrive at the same moment create one document.
     *
     * <p>The id comes from the sender of the request, such as the browser, which keeps it for as long as it repeats
     * the request. An id that was used before for something else swallows the new document, so ids are never reused.
     *
     * <p><b>Example:</b>
     * {@snippet lang = java:
     * call.edits().createDocumentOnce(DocumentRef.of(input.id()), NOTE, null, input.title(), content);
     * }
     *
     * @param document the id the document gets, a version 7 UUID as {@code StableIds} and the browser SDK make them;
     *                 the host refuses the edits for any other
     * @param type     the document type
     * @param folder   the id of the folder, or {@code null} for the top of the project
     * @param name     the document's name
     * @param content  the content as JSON, in the type's current data version
     * @return these edits
     * @throws NullPointerException if {@code document}, {@code type}, {@code name} or {@code content} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _, _, _ -> this")
    ToolEdits createDocumentOnce(@NotNull final DocumentRef document,
                                 @NotNull final DocumentType<?> type,
                                 @Nullable final String folder,
                                 @NotNull final String name,
                                 @NotNull final JsonNode content);

    /**
     * Moves a document to the trash.
     *
     * @param document the document
     * @param version  the version the tool read, at least 1
     * @return these edits
     * @throws NullPointerException     if {@code document} is {@code null}
     * @throws IllegalArgumentException if {@code version} is less than 1
     */
    @NotNull
    @Contract("_, _ -> this")
    ToolEdits deleteDocument(@NotNull final DocumentRef document, final long version);

    /**
     * Renames a document.
     *
     * @param document the document
     * @param version  the version the tool read, at least 1
     * @param name     the new name
     * @return these edits
     * @throws NullPointerException     if {@code document} or {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code version} is less than 1
     */
    @NotNull
    @Contract("_, _, _ -> this")
    ToolEdits renameDocument(@NotNull final DocumentRef document, final long version, @NotNull final String name);

    /**
     * Moves a document to another folder.
     *
     * @param document the document
     * @param version  the version the tool read, at least 1
     * @param folder   the id of the new folder, or {@code null} for the top of the project
     * @return these edits
     * @throws NullPointerException     if {@code document} is {@code null}
     * @throws IllegalArgumentException if {@code version} is less than 1
     */
    @NotNull
    @Contract("_, _, _ -> this")
    ToolEdits moveDocument(@NotNull final DocumentRef document, final long version, @Nullable final String folder);

    /**
     * Asks the host to keep every edit of the call as a suggestion, whatever the agent's mode allows.
     *
     * @return these edits
     */
    @NotNull
    @Contract("-> this")
    ToolEdits suggest();

    /**
     * Asks Parison to bring the rows other documents hold for a document in step with it when the call is stored.
     *
     * <p>Every document the call changes is followed without asking. Ask for one the call does not change, before it
     * relies on rows that may still be owed: an action that writes the text of a line asks for the dialogue, so the
     * line has its row even if it was added while the translation table was busy. Nothing of the document itself
     * changes, so this is no edit: it needs no intent and waits for no review. It is done after the edits of the call
     * and can not refuse it. A document of another project or one that is gone is passed over.
     *
     * <p>It writes, so it is done only if whoever runs the action may change {@code owner} without a review. An action
     * that only reads may ask for it: run by a viewer it stores nothing and answers with the rows as they are, so it
     * must cope with rows that are still owed.
     *
     * @param owner the document whose rows are brought in step
     * @return these edits
     * @throws NullPointerException if {@code owner} is {@code null}
     * @since 0.1.0
     * @see de.splatgames.parison.module.api.document.write.ContentFollower
     */
    @NotNull
    @Contract("_ -> this")
    ToolEdits follow(@NotNull final DocumentRef owner);

    /**
     * Returns the edits added so far.
     *
     * @return the edits in the order they were added
     */
    @NotNull
    @Unmodifiable
    List<Edit> edits();

    /**
     * Returns the documents whose rows are brought in step when the call is stored.
     *
     * @return the documents asked for with {@link #follow(DocumentRef)}, each once
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    Set<DocumentRef> followed();

    /**
     * Tells whether the tool asked for suggestions.
     *
     * @return {@code true} once {@link #suggest()} was called
     */
    boolean suggested();
}
