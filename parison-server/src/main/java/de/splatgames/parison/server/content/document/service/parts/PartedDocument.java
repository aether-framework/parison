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

package de.splatgames.parison.server.content.document.service.parts;

import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.PartRow;
import de.splatgames.parison.server.content.document.service.DocumentService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The requests and results of reading and saving a document stored in parts, part by part, and the bounds of one
 * call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentService#saveParts
 */
public final class PartedDocument {

    /**
     * The largest page of the part index.
     */
    public static final int MAX_INDEX_PAGE = 4096;

    /**
     * The most keys one read names.
     */
    public static final int MAX_READ_KEYS = 2048;

    /**
     * The most layers one question about their uses names.
     */
    public static final int MAX_USE_LAYERS = 100;

    /**
     * The most part contents one read returns, in UTF-8 bytes of their stored text; parts beyond it are named as
     * omitted, for the next read.
     */
    public static final long READ_BUDGET_BYTES = 8L * 1024 * 1024;

    /**
     * The most parts one save writes.
     */
    public static final int MAX_SAVE_PARTS = 1024;

    /**
     * The largest part, in UTF-8 bytes of its canonical JSON text.
     */
    public static final int MAX_PART_BYTES = 1024 * 1024;

    /**
     * Prevents instantiation; the class only holds records and bounds.
     */
    private PartedDocument() {
    }

    /**
     * A save of the head and some parts.
     *
     * @param dataVersion the data version the content is in, which must be the module's current one
     * @param head        the head's new content, or {@code null} to leave the head
     * @param parts       the parts' new content, each key once
     * @param saveId      the id the client gave the save, or {@code null} if it gave none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Save(int dataVersion,
                       @Nullable HeadChange head,
                       @NotNull @Unmodifiable List<PartChange> parts,
                       @Nullable String saveId) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if {@code parts} is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Save {
            parts = List.copyOf(Objects.requireNonNull(parts, "parts"));
        }

        /**
         * Creates a save without an id.
         *
         * @param dataVersion the data version the content is in
         * @param head        the head's new content, or {@code null} to leave the head
         * @param parts       the parts' new content, each key once
         * @throws NullPointerException if {@code parts} is or contains {@code null}
         */
        public Save(final int dataVersion,
                    @Nullable final HeadChange head,
                    @NotNull @Unmodifiable final List<PartChange> parts) {
            this(dataVersion, head, parts, null);
        }
    }

    /**
     * A new content of the head.
     *
     * @param content      the content
     * @param baseRevision the head's revision the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record HeadChange(@NotNull JsonNode content, long baseRevision) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code content} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public HeadChange {
            Objects.requireNonNull(content, "content");
        }
    }

    /**
     * A new content of one part.
     *
     * @param key          the part's key
     * @param content      the content, or {@code null} to remove the part
     * @param baseRevision the part's revision the change is based on; 0 for a part the client believes absent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record PartChange(@NotNull String key, @Nullable JsonNode content, long baseRevision) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code key} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PartChange {
            Objects.requireNonNull(key, "key");
        }
    }

    /**
     * One part as a read or a save returns it.
     *
     * @param key         the part's key
     * @param content     the content as compact JSON, or {@code null} if the part does not exist; empty in an index
     * @param revision    the version of the save that last wrote it; 0 if it does not exist
     * @param hash        the SHA-256 of the content text, or {@code null} if the part does not exist
     * @param bytes       the length of the content text in UTF-8 bytes
     * @param dataVersion the data version of the content
     * @param saveId      the id its client gave the save that last wrote it, or {@code null} if it gave none,
     *                    something else wrote it last, or it does not exist
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Part(@NotNull String key,
                       @Nullable String content,
                       long revision,
                       @Nullable String hash,
                       int bytes,
                       int dataVersion,
                       @Nullable String saveId) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code key} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Part {
            Objects.requireNonNull(key, "key");
        }

        /**
         * Describes stored parts.
         *
         * @param rows the stored parts
         * @return the parts in the same order; a removal without content has revision 0
         */
        @NotNull
        @Unmodifiable
        public static List<Part> of(@NotNull final Collection<PartRow> rows) {
            final List<Part> parts = new ArrayList<>(rows.size());
            for (final PartRow row : rows) {
                parts.add(new Part(row.key(), row.content(), row.content() == null ? 0 : row.revision(), row.hash(),
                        row.bytes(), row.dataVersion(), row.content() == null ? null : row.saveId()));
            }
            return List.copyOf(parts);
        }
    }

    /**
     * A page of the parts of a document, without content.
     *
     * @param document the document
     * @param parts    the parts of the page, sorted by key, with empty content
     * @param next     the key to read the next page after, or {@code null} on the last page
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Index(@NotNull DocumentEntity document,
                       @NotNull @Unmodifiable List<Part> parts,
                       @Nullable String next) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Index {
            Objects.requireNonNull(document, "document");
            parts = List.copyOf(parts);
        }
    }

    /**
     * Parts read from a document.
     *
     * @param document    the document
     * @param dataVersion the data version of every returned content, the module's current one
     * @param head        the head, or {@code null} if it was not asked for
     * @param parts       the parts read, sorted by key
     * @param absent      the keys asked for that name no part, in the order asked
     * @param omitted     the keys asked for that were left out to keep the answer within its budget, in the order
     *                    asked
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Read(@NotNull DocumentEntity document,
                       int dataVersion,
                       @Nullable JsonNode head,
                       @NotNull @Unmodifiable List<Part> parts,
                       @NotNull @Unmodifiable List<String> absent,
                       @NotNull @Unmodifiable List<String> omitted) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a component other than {@code head} is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Read {
            Objects.requireNonNull(document, "document");
            parts = List.copyOf(parts);
            absent = List.copyOf(absent);
            omitted = List.copyOf(omitted);
        }
    }

    /**
     * The outcome of a save or a restore.
     *
     * @param document the document after it
     * @param head     the head as stored, or {@code null} if the save did not send one and the restore left it
     * @param parts    the parts the save named, sorted by key, as stored after it; a removed or absent part has
     *                 {@code null} content
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Saved(@NotNull DocumentEntity document,
                        @Nullable JsonNode head,
                        @NotNull @Unmodifiable List<Part> parts) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component other than {@code head} is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Saved {
            Objects.requireNonNull(document, "document");
            parts = List.copyOf(parts);
        }
    }
}
