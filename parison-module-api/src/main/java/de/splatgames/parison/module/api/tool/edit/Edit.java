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
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * One change a tool proposes, in the terms the host applies it in: a value at a path, an object of an object set, a
 * cell of a grid, or a whole document.
 *
 * <p>Tools build edits with {@link ToolEdits}; the host reads them. Every edit that replaces or removes something
 * names what the tool read there, its <em>base</em>. The host applies an edit only while the current value still
 * equals its base, treats an edit whose value is already there as done, and refuses every other edit with the name of
 * whoever changed the value, so an agent never writes over a value it did not see. Painting cells is the exception the
 * editors make as well: a cell whose base no longer holds is painted anyway, and the person who painted it before is
 * told.
 *
 * <p>The encodings are those of the rest of Parison and nothing new: a path is the history's {@link DocumentPath}, an
 * object edit carries the fields of the live object operation of its kind, a cell edit the coordinates and the
 * unsigned 32-bit value of a grid cell.
 *
 * <p>The cases are records, immutable and thread-safe as far as the JSON they hold is not changed afterwards.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolEdits
 */
public sealed interface Edit {

    /**
     * Returns the least intent a tool needs to make this edit.
     *
     * @return {@link ToolIntent#ADD}, {@link ToolIntent#CHANGE} or {@link ToolIntent#DELETE}
     */
    @NotNull
    ToolIntent intent();

    /**
     * Sets or removes the value at a path of a document stored as one whole.
     *
     * @param document the document
     * @param path     the place of the value
     * @param base     the value the tool read there; {@code null} if there was none
     * @param value    the new value; {@code null} to remove the value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record PathEdit(@NotNull DocumentRef document,
                    @NotNull DocumentPath path,
                    @Nullable JsonNode base,
                    @Nullable JsonNode value) implements Edit {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code document} or {@code path} is {@code null}
         * @throws IllegalArgumentException if {@code path} is the root, or both {@code base} and {@code value} are
         *                                  {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PathEdit {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(path, "path");
            if (path.isRoot()) {
                throw new IllegalArgumentException("A path edit changes a value inside the content; to replace a "
                        + "whole document, set its top-level values one by one");
            }
            if (base == null && value == null) {
                throw new IllegalArgumentException("A path edit at " + path + " removes a value that was not there");
            }
        }

        /**
         * Returns the least intent a tool needs: adding where nothing was, changing, or removing.
         *
         * @return the intent
         */
        @NotNull
        @Override
        public ToolIntent intent() {
            if (this.base == null) {
                return ToolIntent.ADD;
            }
            return this.value == null ? ToolIntent.DELETE : ToolIntent.CHANGE;
        }
    }

    /**
     * Creates, updates, moves or deletes one object of an object set, as the live object operation of the same action
     * does.
     *
     * <p>The fields are those of the live operation's payload: {@code part} names the object kind, {@code layer} the
     * layer, {@code id} the object's stable id; {@code content} is the whole object of a creation, the properties an
     * update sets ({@code null} values remove a property) or the new anchor {@code {"x": ..., "y": ...}} of a move, and
     * {@code null} for a deletion. The base holds the old value of every property an update or move sets, {@code null}
     * for one that was not set, and the whole object for a deletion. An update or move whose base leaves out a
     * property it sets is refused here, because nobody could tell whether someone changed that property since the
     * tool read it.
     *
     * @param document the document that holds the object set
     * @param part     the name of the object kind
     * @param layer    the layer
     * @param id       the object's id
     * @param action   what happens to the object
     * @param content  the object, the changes or the anchor; {@code null} for a deletion
     * @param base     what the tool read of the object; {@code null} for a creation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ObjectEdit(@NotNull DocumentRef document,
                      @NotNull String part,
                      @NotNull String layer,
                      @NotNull String id,
                      @NotNull ObjectAction action,
                      @Nullable JsonNode content,
                      @Nullable JsonNode base) implements Edit {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code document}, {@code part}, {@code layer}, {@code id} or
         *                                  {@code action} is {@code null}
         * @throws IllegalArgumentException if {@code content} or {@code base} is missing or present against the
         *                                  action, or is not a JSON object, or the base of an update or move does not
         *                                  name a property the edit sets
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ObjectEdit {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(part, "part");
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(action, "action");
            if ((content == null) != (action == ObjectAction.DELETE)) {
                throw new IllegalArgumentException("An object " + action.name().toLowerCase(Locale.ROOT)
                        + " of " + id + (content == null ? " needs its content" : " carries no content"));
            }
            if ((base == null) != (action == ObjectAction.CREATE)) {
                throw new IllegalArgumentException("An object " + action.name().toLowerCase(Locale.ROOT)
                        + " of " + id + (base == null ? " names what the tool read of the object"
                        : " has no base, since the object does not exist yet"));
            }
            if ((content != null && !content.isObject()) || (base != null && !base.isObject())) {
                throw new IllegalArgumentException("The content and the base of an object edit are JSON objects");
            }
            if ((action == ObjectAction.UPDATE || action == ObjectAction.MOVE) && content != null && base != null) {
                for (final String property : content.propertyNames()) {
                    if (!base.has(property)) {
                        throw new IllegalArgumentException("An object " + action.name().toLowerCase(Locale.ROOT)
                                + " of " + id + " sets \"" + property + "\" but its base does not name what the tool "
                                + "read of it; name its old value, or null if it was not set");
                    }
                }
            }
        }

        /**
         * Returns the least intent a tool needs: adding for a creation, deleting for a deletion, else changing.
         *
         * @return the intent
         */
        @NotNull
        @Override
        public ToolIntent intent() {
            return switch (this.action) {
                case CREATE -> ToolIntent.ADD;
                case UPDATE, MOVE -> ToolIntent.CHANGE;
                case DELETE -> ToolIntent.DELETE;
            };
        }
    }

    /**
     * Paints one cell of a grid layer.
     *
     * <p>Cells are named in grid coordinates; the host groups the cells of a call by their
     * {@value GridChunk#SIZE}-by-{@value GridChunk#SIZE} chunk, which is the unit of a cell suggestion.
     *
     * @param document the document that holds the grid
     * @param part     the name of the grid kind
     * @param layer    the layer
     * @param x        the column
     * @param y        the row
     * @param base     the value the tool read in the cell, an unsigned 32-bit number; 0 for an empty cell
     * @param value    the new value, an unsigned 32-bit number; 0 clears the cell
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CellEdit(@NotNull DocumentRef document,
                    @NotNull String part,
                    @NotNull String layer,
                    int x,
                    int y,
                    long base,
                    long value) implements Edit {

        /**
         * The largest value of a cell.
         */
        public static final long MAX_VALUE = 0xFFFF_FFFFL;

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code document}, {@code part} or {@code layer} is {@code null}
         * @throws IllegalArgumentException if {@code base} or {@code value} is outside 0 to {@link #MAX_VALUE}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CellEdit {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(part, "part");
            Objects.requireNonNull(layer, "layer");
            if (base < 0 || base > MAX_VALUE || value < 0 || value > MAX_VALUE) {
                throw new IllegalArgumentException("A cell holds an unsigned 32-bit value; the cell " + x + "," + y
                        + " was given " + base + " and " + value);
            }
        }

        /**
         * Returns the least intent a tool needs: adding into an empty cell, clearing as deleting, else changing.
         *
         * @return the intent
         */
        @NotNull
        @Override
        public ToolIntent intent() {
            if (this.base == 0) {
                return ToolIntent.ADD;
            }
            return this.value == 0 ? ToolIntent.DELETE : ToolIntent.CHANGE;
        }
    }

    /**
     * Creates, deletes, renames or moves a whole document.
     *
     * <p>Which components an action uses:
     * <ul>
     *   <li>{@link DocumentAction#CREATE}: {@code type}, {@code folder} (or {@code null} for the top of the project),
     *       {@code name} and {@code content}, the document's content as JSON in its current data version, and a
     *       {@code version} of 0; {@code document} is the id the new document gets, or {@code null} for a new id the
     *       host picks.</li>
     *   <li>{@link DocumentAction#CREATE_ONCE}: as a creation, with the id in {@code document}, and nothing at all when
     *       the host has ever known a document of that id.</li>
     *   <li>{@link DocumentAction#DELETE}: {@code document} and the {@code version} the tool read.</li>
     *   <li>{@link DocumentAction#RENAME}: {@code document}, {@code version} and the new {@code name}.</li>
     *   <li>{@link DocumentAction#MOVE}: {@code document}, {@code version} and the new {@code folder}, {@code null} for
     *       the top of the project.</li>
     * </ul>
     * The version is the base of a document edit: a document changed since the tool read it is not deleted, renamed
     * or moved.
     *
     * @param action   what happens to the document
     * @param document the document; for a creation the id it gets, or {@code null} for one the host picks
     * @param version  the version the tool read; 0 for a creation
     * @param type     the type of a created document; {@code null} otherwise
     * @param folder   the folder of a created or moved document, or {@code null} for the top of the project
     * @param name     the name of a created or renamed document; {@code null} otherwise
     * @param content  the content of a created document; {@code null} otherwise
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DocumentEdit(@NotNull DocumentAction action,
                        @Nullable DocumentRef document,
                        long version,
                        @Nullable DocumentType<?> type,
                        @Nullable String folder,
                        @Nullable String name,
                        @Nullable JsonNode content) implements Edit {

        /**
         * Checks that the components fit the action.
         *
         * @throws NullPointerException     if {@code action} is {@code null}
         * @throws IllegalArgumentException if a component the action needs is missing, or one it does not use is
         *                                  present
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DocumentEdit {
            Objects.requireNonNull(action, "action");
            final boolean create = action.creates();
            if ((action != DocumentAction.CREATE && document == null) || create != (type != null)
                    || create != (content != null) || create != (version == 0)) {
                throw new IllegalArgumentException("A document " + action.name().toLowerCase(Locale.ROOT)
                        + (create ? " names a type and its content, and no version"
                        : " names the document and the version the tool read, and no type or content"));
            }
            if (!create && version < 1) {
                throw new IllegalArgumentException("Document versions start at 1; " + version + " was given");
            }
            if ((name != null) != (create || action == DocumentAction.RENAME)) {
                throw new IllegalArgumentException("Only a creation and a renaming name the document");
            }
            if (folder != null && !create && action != DocumentAction.MOVE) {
                throw new IllegalArgumentException("Only a creation and a move name a folder");
            }
        }

        /**
         * Returns the least intent a tool needs: adding for a creation, deleting for a deletion, else changing.
         *
         * @return the intent
         */
        @NotNull
        @Override
        public ToolIntent intent() {
            return switch (this.action) {
                case CREATE, CREATE_ONCE -> ToolIntent.ADD;
                case RENAME, MOVE -> ToolIntent.CHANGE;
                case DELETE -> ToolIntent.DELETE;
            };
        }
    }

    /**
     * What an object edit does, named like the live object operations ({@code objects.create} and so on).
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum ObjectAction {

        /**
         * Creates the object.
         */
        CREATE,

        /**
         * Sets or removes properties.
         */
        UPDATE,

        /**
         * Moves the anchor.
         */
        MOVE,

        /**
         * Deletes the object.
         */
        DELETE;

        /**
         * Returns the kind of the live operation of this action.
         *
         * @return for example {@code objects.update}
         */
        @NotNull
        public String liveKind() {
            return "objects." + this.name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * What a document edit does.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum DocumentAction {

        /**
         * Creates a document.
         */
        CREATE,

        /**
         * Creates a document under a given id unless the host has ever known a document of that id.
         */
        CREATE_ONCE,

        /**
         * Moves a document to the trash.
         */
        DELETE,

        /**
         * Renames a document.
         */
        RENAME,

        /**
         * Moves a document to another folder.
         */
        MOVE;

        /**
         * Tells whether the action creates a document, and so names its type, name and content.
         *
         * @return {@code true} for {@link #CREATE} and {@link #CREATE_ONCE}
         */
        public boolean creates() {
            return this == CREATE || this == CREATE_ONCE;
        }
    }
}
