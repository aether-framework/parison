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


package de.splatgames.parison.server.content.reference.service;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Points the references of content at other files, revisions and documents, as an import does when the files and
 * documents it brings get new ids.
 *
 * <p>Two ways find what to change. {@link #viaCodec(JsonNode, Codec)} changes what a marked codec finds, which is how
 * a module's own content and a payload its contributor can read are re-pointed, and {@link #follow(JsonNode, List)}
 * what a document type's finder finds. {@link #byShape(JsonNode)} is for content whose module cannot say where its
 * references are, such as the data of a payload no installed module can read: it changes every map of the core's
 * encoding of a file reference ({@code {"asset": id}}, optionally with {@code "revision"}), and every text that is
 * exactly the id of a file or document the import renames, or such a document's id followed by
 * {@value ReferenceKind#ELEMENT_SEPARATOR} and the id of an element. Ids are random, so a text that is exactly an id
 * the import renames is a reference to that file or document. A longer text that only contains such an id is left
 * alone and noted ({@link #left()}).
 *
 * <p>A reference that pinned a revision the new file holds keeps its pin, with the revision's new number; a pin on a
 * revision the new file does not hold is dropped and noted ({@link #lostPin()}). Not thread-safe: one instance serves
 * one re-pointing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReferenceRemap {

    /**
     * The length of an id.
     */
    private static final int ID_LENGTH = 36;

    /**
     * Finds ids in a text.
     */
    private static final Pattern ID = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /**
     * The new id of each file by its old id.
     */
    @NotNull
    private final Map<UUID, UUID> fileIds;

    /**
     * The new number of each revision the new files hold, by old file id and old number.
     */
    @NotNull
    private final Map<UUID, Map<Integer, Integer>> revisions;

    /**
     * The new id of each document by its old id.
     */
    @NotNull
    private final Map<String, String> documentIds;

    /**
     * Set once a pinned reference lost its pin.
     */
    private boolean pinLost;

    /**
     * The old ids content still names after it was re-pointed by shape.
     */
    @NotNull
    private final Set<String> left = new HashSet<>();

    /**
     * Creates a re-pointing.
     *
     * @param fileIds     the new id of each file by its old id
     * @param revisions   the new number of each revision the new files hold, by old file id and old number
     * @param documentIds the new id of each document by its old id
     * @throws NullPointerException if an argument is {@code null}
     */
    ReferenceRemap(@NotNull final Map<UUID, UUID> fileIds,
                   @NotNull final Map<UUID, Map<Integer, Integer>> revisions,
                   @NotNull final Map<String, String> documentIds) {
        this.fileIds = Objects.requireNonNull(fileIds, "fileIds");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.documentIds = Objects.requireNonNull(documentIds, "documentIds");
    }

    /**
     * Tells whether nothing is renamed, so no content changes.
     *
     * @return {@code true} if neither files nor documents get new ids
     */
    boolean isEmpty() {
        return this.fileIds.isEmpty() && this.documentIds.isEmpty();
    }

    /**
     * Tells whether a pinned reference lost its pin so far.
     *
     * @return {@code true} once a pin was dropped
     */
    boolean lostPin() {
        return this.pinLost;
    }

    /**
     * Returns the old ids that content re-pointed by shape still names, inside longer texts or names of fields.
     *
     * @return the ids of renamed files and documents, as the content writes them
     */
    @NotNull
    Set<String> left() {
        return Set.copyOf(this.left);
    }

    /**
     * Re-points the references a codec finds in one piece of content, in place.
     *
     * @param piece the content, a copy the caller owns
     * @param codec the codec of the piece
     * @return {@code true} if a reference was changed; {@code false} also when the piece does not decode
     */
    boolean viaCodec(@NotNull final JsonNode piece, @NotNull final Codec<?> codec) {
        final DataResult<List<FoundReference>> found = References.find(codec, piece);
        if (found.isError()) {
            return false;
        }
        return this.follow(piece, found.result().orElseThrow());
    }

    /**
     * Re-points references at known places of one piece of content, in place.
     *
     * <p>The core's own maps of a file or a document reference are changed field by field. For every other reference
     * the texts at its place that are the target, or the id of the document the target is or is inside, are replaced;
     * the id of an element inside the document stays, since an import keeps those.
     *
     * @param piece the content, a copy the caller owns
     * @param found the references, with their paths in {@code piece}
     * @return {@code true} if a reference was changed
     */
    boolean follow(@NotNull final JsonNode piece, @NotNull final List<FoundReference> found) {
        boolean changed = false;
        for (final FoundReference reference : found) {
            final boolean asset = reference.kind().equals(ReferenceKind.ASSET.id());
            final JsonNode node = reference.path().isEmpty() ? piece : piece.at(reference.path());
            if (asset && node instanceof final ObjectNode object && fileShape(object) != null) {
                changed |= this.file(object, reference.target());
            } else {
                final Map<String, String> texts = asset ? this.fileTexts(reference.target())
                        : this.documentTexts(reference.target());
                changed |= !texts.isEmpty() && replace(piece, reference.path(), node, texts);
            }
        }
        return changed;
    }

    /**
     * Returns what stands for a file reference written as a bare text after the re-pointing.
     *
     * @param target the file's old id
     * @return the new text by the old one; empty if the file gets no new id
     */
    @NotNull
    private Map<String, String> fileTexts(@NotNull final String target) {
        try {
            final UUID moved = this.fileIds.get(UUID.fromString(target));
            return moved == null ? Map.of() : Map.of(target, moved.toString());
        } catch (final IllegalArgumentException notAnId) {
            return Map.of();
        }
    }

    /**
     * Returns what stands for the target of a reference to a document, or to an element inside it, after the
     * re-pointing.
     *
     * @param target the old target
     * @return the new text by the old one, for the target and for the document's bare id; empty if the document gets
     *         no new id
     */
    @NotNull
    private Map<String, String> documentTexts(@NotNull final String target) {
        final int separator = target.indexOf(ReferenceKind.ELEMENT_SEPARATOR);
        final String document = separator < 0 ? target : target.substring(0, separator);
        final String moved = this.documentIds.get(document);
        if (moved == null) {
            return Map.of();
        }
        return separator < 0 ? Map.of(document, moved)
                : Map.of(document, moved, target, moved + target.substring(separator));
    }

    /**
     * Replaces texts at one place of a piece of content and in everything below it.
     *
     * @param piece the piece
     * @param path  the place's path in the piece
     * @param node  the value at the place
     * @param texts the new text by the old one
     * @return {@code true} if a text was replaced
     */
    private static boolean replace(@NotNull final JsonNode piece,
                                   @NotNull final String path,
                                   @NotNull final JsonNode node,
                                   @NotNull final Map<String, String> texts) {
        if (node.isString()) {
            final String moved = texts.get(node.stringValue());
            if (moved == null || path.isEmpty()) {
                return false;
            }
            final int last = path.lastIndexOf('/');
            final String name = path.substring(last + 1);
            final JsonNode parent = piece.at(path.substring(0, last));
            if (parent instanceof final ObjectNode object) {
                object.put(name.replace("~1", "/").replace("~0", "~"), moved);
            } else if (parent instanceof final ArrayNode array) {
                array.set(Integer.parseInt(name), moved);
            }
            return true;
        }
        boolean changed = false;
        final List<JsonNode> open = new ArrayList<>();
        open.add(node);
        while (!open.isEmpty()) {
            final JsonNode next = open.removeLast();
            if (next instanceof final ObjectNode object) {
                for (final Map.Entry<String, JsonNode> field : List.copyOf(object.properties())) {
                    final String moved = field.getValue().isString()
                            ? texts.get(field.getValue().stringValue()) : null;
                    if (moved != null) {
                        object.put(field.getKey(), moved);
                        changed = true;
                    }
                }
            } else if (next instanceof final ArrayNode array) {
                for (int index = 0; index < array.size(); index++) {
                    final String moved = array.get(index).isString()
                            ? texts.get(array.get(index).stringValue()) : null;
                    if (moved != null) {
                        array.set(index, moved);
                        changed = true;
                    }
                }
            }
            next.values().forEach(open::add);
        }
        return changed;
    }

    /**
     * Re-points every file reference of the core's encoding and every text that is exactly the id of a renamed file or
     * document, or an element inside such a document, in one piece of content, in place; notes the old ids it leaves.
     *
     * @param piece the content, a copy the caller owns
     * @return {@code true} if a reference was changed
     */
    boolean byShape(@NotNull final JsonNode piece) {
        boolean changed = false;
        final List<JsonNode> open = new ArrayList<>();
        open.add(piece);
        while (!open.isEmpty()) {
            final JsonNode node = open.removeLast();
            if (node instanceof final ObjectNode object) {
                final String file = fileShape(object);
                if (file != null) {
                    changed |= this.file(object, file);
                    continue;
                }
                for (final Map.Entry<String, JsonNode> field : List.copyOf(object.properties())) {
                    this.noteLeft(field.getKey());
                    final String moved = this.moved(field.getValue());
                    if (moved != null) {
                        object.put(field.getKey(), moved);
                        changed = true;
                    }
                }
            } else if (node instanceof final ArrayNode array) {
                for (int index = 0; index < array.size(); index++) {
                    final String moved = this.moved(array.get(index));
                    if (moved != null) {
                        array.set(index, moved);
                        changed = true;
                    }
                }
            }
            node.values().forEach(open::add);
        }
        return changed;
    }

    /**
     * Returns what a text that is exactly an id becomes, and notes the old ids inside a longer text.
     *
     * @param value the value
     * @return the new text, or {@code null} if the value is no text or stays as it is
     */
    @Nullable
    private String moved(@NotNull final JsonNode value) {
        if (!value.isString()) {
            return null;
        }
        final String text = value.stringValue();
        final String document = this.documentTexts(text).get(text);
        final String moved = document != null ? document : this.fileTexts(text).get(text);
        if (moved == null) {
            this.noteLeft(text);
        }
        return moved;
    }

    /**
     * Notes the ids of renamed files and documents a text contains.
     *
     * @param text the text, which stays as it is
     */
    private void noteLeft(@NotNull final String text) {
        if (text.length() < ID_LENGTH) {
            return;
        }
        final Matcher ids = ID.matcher(text);
        while (ids.find()) {
            final String id = ids.group();
            if (this.documentIds.containsKey(id) || this.fileIds.containsKey(UUID.fromString(id))) {
                this.left.add(id);
            }
        }
    }

    /**
     * Returns the file id of a map of the core's encoding of a file reference.
     *
     * @param object the map
     * @return the file id, or {@code null} if the map is not of that form
     */
    @Nullable
    static String fileShape(@NotNull final ObjectNode object) {
        final JsonNode asset = object.get(AssetRef.ASSET_FIELD);
        if (asset == null || !asset.isString()) {
            return null;
        }
        final JsonNode revision = object.get(AssetRef.REVISION_FIELD);
        if (object.size() != (revision == null ? 1 : 2) || (revision != null && !revision.isInt())) {
            return null;
        }
        try {
            UUID.fromString(asset.stringValue());
        } catch (final IllegalArgumentException notAnId) {
            return null;
        }
        return asset.stringValue();
    }

    /**
     * Returns the document id of a map of the core's encoding of a document reference.
     *
     * @param object the map
     * @return the document id, or {@code null} if the map is not of that form
     */
    @Nullable
    static String documentShape(@NotNull final ObjectNode object) {
        final JsonNode document = object.get(DocumentRef.DOCUMENT_FIELD);
        return object.size() == 1 && document != null && document.isString() && !document.stringValue().isBlank()
                ? document.stringValue() : null;
    }

    /**
     * Points a file reference at the file's new id and its pin at the revision's new number, if the file gets one.
     *
     * @param object the reference's map
     * @param target the file's old id
     * @return {@code true} if it changed
     */
    private boolean file(@NotNull final ObjectNode object, @NotNull final String target) {
        final UUID old;
        try {
            old = UUID.fromString(target);
        } catch (final IllegalArgumentException notAnId) {
            return false;
        }
        final UUID replacement = this.fileIds.get(old);
        if (replacement == null) {
            return false;
        }
        object.put(AssetRef.ASSET_FIELD, replacement.toString());
        final JsonNode pin = object.get(AssetRef.REVISION_FIELD);
        final Integer moved = pin != null && pin.isInt()
                ? this.revisions.getOrDefault(old, Map.of()).get(pin.intValue()) : null;
        if (moved != null) {
            object.put(AssetRef.REVISION_FIELD, moved.intValue());
        } else if (object.remove(AssetRef.REVISION_FIELD) != null) {
            this.pinLost = true;
        }
        return true;
    }
}
