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
package de.splatgames.parison.module.api.tool.internal;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.CellEdits;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.edit.ObjectEdits;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * The edits of one tool call, recorded in order: the one implementation of {@link ToolEdits}, used by the server and
 * by the module test kit alike, so a tool's edits are the same wherever it runs.
 *
 * <p>The class is internal to Parison and not for modules. Instances are confined to the call's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RecordedEdits implements ToolEdits {

    /**
     * The edits in order.
     */
    @NotNull
    private final List<Edit> edits = new ArrayList<>();

    /**
     * The documents whose rows are brought in step, in the order they were asked for.
     */
    @NotNull
    private final Set<DocumentRef> followed = new LinkedHashSet<>();

    /**
     * Whether the tool asked for suggestions.
     */
    private boolean suggested;

    /**
     * Creates empty edits.
     */
    public RecordedEdits() {
    }

    /**
     * Records a path edit.
     *
     * @param document the document
     * @param path     the place of the value
     * @param base     the value read, or {@code null}
     * @param value    the new value, or {@code null}
     * @return these edits
     */
    @NotNull
    @Override
    public ToolEdits set(@NotNull final DocumentRef document,
                         @NotNull final DocumentPath path,
                         @Nullable final JsonNode base,
                         @Nullable final JsonNode value) {
        this.edits.add(new Edit.PathEdit(document, path, base, value));
        return this;
    }

    /**
     * Records a path edit of texts.
     *
     * @param document the document
     * @param path     the place of the text
     * @param base     the text read, or {@code null}
     * @param value    the new text, or {@code null}
     * @return these edits
     */
    @NotNull
    @Override
    public ToolEdits setText(@NotNull final DocumentRef document,
                             @NotNull final DocumentPath path,
                             @Nullable final String base,
                             @Nullable final String value) {
        return this.set(document, path, base == null ? null : StringNode.valueOf(base),
                value == null ? null : StringNode.valueOf(value));
    }

    /**
     * Returns the object edits of a layer.
     *
     * @param document the document
     * @param kind     the object kind
     * @param layer    the layer
     * @return the object edits
     */
    @NotNull
    @Override
    public ObjectEdits objects(@NotNull final DocumentRef document,
                               @NotNull final PartKind<? extends ObjectBucket<?>> kind,
                               @NotNull final String layer) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(layer, "layer");
        return new LayerObjects(document, kind.name(), layer);
    }

    /**
     * Returns the cell edits of a layer.
     *
     * @param document the document
     * @param kind     the grid kind
     * @param layer    the layer
     * @return the cell edits
     */
    @NotNull
    @Override
    public CellEdits cells(@NotNull final DocumentRef document,
                           @NotNull final PartKind<GridChunk> kind,
                           @NotNull final String layer) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(layer, "layer");
        return (x, y, base, value) -> {
            this.edits.add(new Edit.CellEdit(document, kind.name(), layer, x, y, base, value));
            return this.cells(document, kind, layer);
        };
    }

    /**
     * Records a document creation.
     *
     * @param type    the type
     * @param folder  the folder, or {@code null}
     * @param name    the name
     * @param content the content
     * @return these edits
     */
    @NotNull
    @Override
    public ToolEdits createDocument(@NotNull final DocumentType<?> type,
                                    @Nullable final String folder,
                                    @NotNull final String name,
                                    @NotNull final JsonNode content) {
        this.edits.add(new Edit.DocumentEdit(Edit.DocumentAction.CREATE, null, 0,
                Objects.requireNonNull(type, "type"), folder, Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(content, "content")));
        return this;
    }

    /**
     * Records a document creation under a new stable id.
     *
     * @param type    the type
     * @param folder  the folder, or {@code null}
     * @param name    the name
     * @param content the content
     * @return the reference the document will have
     */
    @NotNull
    @Override
    public DocumentRef createDocumentAs(@NotNull final DocumentType<?> type,
                                       @Nullable final String folder,
                                       @NotNull final String name,
                                       @NotNull final JsonNode content) {
        final DocumentRef document = DocumentRef.of(StableIds.next());
        this.edits.add(new Edit.DocumentEdit(Edit.DocumentAction.CREATE, document, 0,
                Objects.requireNonNull(type, "type"), folder, Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(content, "content")));
        return document;
    }

    /**
     * Records a creation that happens at most once.
     *
     * @param document the id the document gets
     * @param type     the type
     * @param folder   the folder, or {@code null}
     * @param name     the name
     * @param content  the content
     * @return these edits
     */
    @NotNull
    @Override
    public ToolEdits createDocumentOnce(@NotNull final DocumentRef document,
                                        @NotNull final DocumentType<?> type,
                                        @Nullable final String folder,
                                        @NotNull final String name,
                                        @NotNull final JsonNode content) {
        this.edits.add(new Edit.DocumentEdit(Edit.DocumentAction.CREATE_ONCE,
                Objects.requireNonNull(document, "document"), 0, Objects.requireNonNull(type, "type"), folder,
                Objects.requireNonNull(name, "name"), Objects.requireNonNull(content, "content")));
        return this;
    }

    /**
     * Records a document deletion.
     *
     * @param document the document
     * @param version  the version read
     * @return these edits
     */
    @NotNull
    @Override
    public ToolEdits deleteDocument(@NotNull final DocumentRef document, final long version) {
        this.edits.add(new Edit.DocumentEdit(Edit.DocumentAction.DELETE, Objects.requireNonNull(document, "document"),
                version, null, null, null, null));
        return this;
    }

    /**
     * Records a renaming.
     *
     * @param document the document
     * @param version  the version read
     * @param name     the new name
     * @return these edits
     */
    @NotNull
    @Override
    public ToolEdits renameDocument(@NotNull final DocumentRef document, final long version,
                                    @NotNull final String name) {
        this.edits.add(new Edit.DocumentEdit(Edit.DocumentAction.RENAME, Objects.requireNonNull(document, "document"),
                version, null, null, Objects.requireNonNull(name, "name"), null));
        return this;
    }

    /**
     * Records a move.
     *
     * @param document the document
     * @param version  the version read
     * @param folder   the new folder, or {@code null}
     * @return these edits
     */
    @NotNull
    @Override
    public ToolEdits moveDocument(@NotNull final DocumentRef document, final long version,
                                  @Nullable final String folder) {
        this.edits.add(new Edit.DocumentEdit(Edit.DocumentAction.MOVE, Objects.requireNonNull(document, "document"),
                version, null, folder, null, null));
        return this;
    }

    /**
     * Records that the tool asked for suggestions.
     *
     * @return these edits
     */
    @NotNull
    @Override
    public ToolEdits suggest() {
        this.suggested = true;
        return this;
    }

    /**
     * Records that the rows held for a document are to be brought in step.
     *
     * @param owner the document
     * @return these edits
     */
    @NotNull
    @Override
    public ToolEdits follow(@NotNull final DocumentRef owner) {
        this.followed.add(Objects.requireNonNull(owner, "owner"));
        return this;
    }

    /**
     * Returns a copy of the documents to follow.
     *
     * @return the documents, each once
     */
    @NotNull
    @Unmodifiable
    @Override
    public Set<DocumentRef> followed() {
        return Set.copyOf(this.followed);
    }

    /**
     * Returns a copy of the edits.
     *
     * @return the edits in order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<Edit> edits() {
        return List.copyOf(this.edits);
    }

    /**
     * Tells whether the tool asked for suggestions.
     *
     * @return {@code true} once {@link #suggest()} was called
     */
    @Override
    public boolean suggested() {
        return this.suggested;
    }

    /**
     * The object edits of one layer, recorded into the enclosing edits.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class LayerObjects implements ObjectEdits {

        /**
         * The document.
         */
        @NotNull
        private final DocumentRef document;

        /**
         * The object kind's name.
         */
        @NotNull
        private final String part;

        /**
         * The layer.
         */
        @NotNull
        private final String layer;

        /**
         * Creates the object edits.
         *
         * @param document the document
         * @param part     the object kind's name
         * @param layer    the layer
         */
        LayerObjects(@NotNull final DocumentRef document, @NotNull final String part, @NotNull final String layer) {
            this.document = document;
            this.part = part;
            this.layer = layer;
        }

        /**
         * Records a creation.
         *
         * @param id     the object's id
         * @param object the object
         * @return these object edits
         */
        @NotNull
        @Override
        public ObjectEdits create(@NotNull final String id, @NotNull final ObjectNode object) {
            return this.add(id, Edit.ObjectAction.CREATE, Objects.requireNonNull(object, "object"), null);
        }

        /**
         * Records an update.
         *
         * @param id      the object's id
         * @param changes the properties to set
         * @param base    the old values
         * @return these object edits
         */
        @NotNull
        @Override
        public ObjectEdits update(@NotNull final String id,
                                  @NotNull final ObjectNode changes,
                                  @NotNull final ObjectNode base) {
            return this.add(id, Edit.ObjectAction.UPDATE, Objects.requireNonNull(changes, "changes"),
                    Objects.requireNonNull(base, "base"));
        }

        /**
         * Records a move.
         *
         * @param id   the object's id
         * @param x    the new horizontal position
         * @param y    the new vertical position
         * @param base the old position
         * @return these object edits
         */
        @NotNull
        @Override
        public ObjectEdits move(@NotNull final String id, final double x, final double y,
                                @NotNull final ObjectNode base) {
            final ObjectNode anchor = JsonNodeFactory.instance.objectNode().put("x", x).put("y", y);
            return this.add(id, Edit.ObjectAction.MOVE, anchor, Objects.requireNonNull(base, "base"));
        }

        /**
         * Records a deletion.
         *
         * @param id   the object's id
         * @param base the whole object
         * @return these object edits
         */
        @NotNull
        @Override
        public ObjectEdits delete(@NotNull final String id, @NotNull final ObjectNode base) {
            return this.add(id, Edit.ObjectAction.DELETE, null, Objects.requireNonNull(base, "base"));
        }

        /**
         * Records one object edit, with copies of the JSON so later changes to the caller's nodes do not reach it.
         *
         * @param id      the object's id
         * @param action  the action
         * @param content the content, or {@code null}
         * @param base    the base, or {@code null}
         * @return these object edits
         */
        @NotNull
        private ObjectEdits add(@NotNull final String id,
                                @NotNull final Edit.ObjectAction action,
                                @Nullable final ObjectNode content,
                                @Nullable final ObjectNode base) {
            RecordedEdits.this.edits.add(new Edit.ObjectEdit(this.document, this.part, this.layer,
                    Objects.requireNonNull(id, "id"), action, content == null ? null : content.deepCopy(),
                    base == null ? null : base.deepCopy()));
            return this;
        }
    }
}
