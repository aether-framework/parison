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

package de.splatgames.parison.server.content.document.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The request and response bodies of reading and saving documents stored in parts, part by part.
 *
 * <p>A part's revision is the version of the save that last wrote it; a part that does not exist has revision 0. The
 * head has a revision of the same kind.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PartViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private PartViews() {
    }

    /**
     * One part in a list of parts, without its content.
     *
     * @param key         the part's key
     * @param revision    the version of the save that last wrote it
     * @param hash        the SHA-256 of its stored JSON text, in lower-case hex
     * @param size        the length of its stored JSON text in UTF-8 bytes
     * @param dataVersion the data version it is stored in
     * @param saveId      the id its client gave the save that last wrote it, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PartIndexEntry", description = "One part of a document stored in parts, without its content.")
    public record IndexEntry(
            @Schema(description = "The part's key.", example = "grid/ground/0,0") @NotNull String key,
            @Schema(description = "The version of the save that last wrote the part.", example = "12") long revision,
            @Schema(description = "The SHA-256 of the part's stored JSON text, in lower-case hex; equal hashes mean "
                    + "equal content.") @NotNull String hash,
            @Schema(description = "The length of the part's stored JSON text in UTF-8 bytes.", example = "1180")
            int size,
            @Schema(description = "The data version the part is stored in; a part of an older data version is "
                    + "migrated when it is read.", example = "1") int dataVersion,
            @Schema(description = "The id its client gave the save that last wrote the part; null if that save had "
                    + "no id or something else wrote the part last, such as a live edit or a restore.",
                    nullable = true) @Nullable String saveId) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code key} or {@code hash} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IndexEntry {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(hash, "hash");
        }
    }

    /**
     * The parts of a document, without their content.
     *
     * @param summary      the document
     * @param headRevision the head's revision
     * @param parts        the parts of the page, sorted by key
     * @param next         the key to pass as {@code after} for the next page, or {@code null} on the last page
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PartIndex", description = "A page of the parts of a document stored in parts, without content.")
    public record Index(
            @Schema(description = "The document.") @NotNull DocumentViews.Summary summary,
            @Schema(description = "The version of the save that last changed the head.", example = "9")
            long headRevision,
            @ArraySchema(arraySchema = @Schema(description = "The parts of the page, sorted by key."))
            @NotNull @Unmodifiable List<IndexEntry> parts,
            @Schema(description = "The key to pass as after for the next page; null on the last page.",
                    nullable = true) @Nullable String next) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Index {
            Objects.requireNonNull(summary, "summary");
            parts = List.copyOf(parts);
        }
    }

    /**
     * The body of a request that reads parts.
     *
     * @param keys the keys of the parts to read
     * @param head whether to read the head too
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReadParts", description = "Names the parts to read, and whether to read the head.")
    public record ReadRequest(
            @ArraySchema(arraySchema = @Schema(description = "The keys of the parts to read, at most 2048; a key "
                    + "named twice counts once.", requiredMode = Schema.RequiredMode.REQUIRED))
            @Nullable List<String> keys,
            @Schema(description = "Whether to read the head too; false if absent.", example = "true")
            @Nullable Boolean head) {
    }

    /**
     * The head of a document stored in parts.
     *
     * @param content  the head's content
     * @param revision the head's revision
     * @param saveId   the id its client gave the save that last changed the head, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PartHead", description = "The head of a document stored in parts.")
    public record Head(
            @Schema(description = "The head as the module encodes it, in the current data version.")
            @NotNull JsonNode content,
            @Schema(description = "The version of the save that last changed the head.", example = "9")
            long revision,
            @Schema(description = "The id its client gave the save that last changed the head; null if that save "
                    + "had no id or something else changed the head last.", nullable = true)
            @Nullable String saveId) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code content} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Head {
            Objects.requireNonNull(content, "content");
        }
    }

    /**
     * One part with its content.
     *
     * @param key      the part's key
     * @param content  the part's content, or {@code null} if it does not exist (after a removal)
     * @param revision the version of the save that last wrote it; 0 if it does not exist
     * @param hash     the SHA-256 of its stored JSON text, or {@code null} if it does not exist
     * @param saveId   the id its client gave the save that last wrote it, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Part", description = "One part of a document stored in parts, with its content.")
    public record Part(
            @Schema(description = "The part's key.", example = "grid/ground/0,0") @NotNull String key,
            @Schema(description = "The part as the module encodes it, in the current data version; null if the part "
                    + "does not exist.", nullable = true) @Nullable JsonNode content,
            @Schema(description = "The version of the save that last wrote the part; 0 if it does not exist.",
                    example = "12") long revision,
            @Schema(description = "The SHA-256 of the part's stored JSON text, in lower-case hex; null if the part "
                    + "does not exist.", nullable = true) @Nullable String hash,
            @Schema(description = "The id its client gave the save that last wrote the part (saveId of the save "
                    + "request); null if that save had no id, something else wrote the part last, such as a live "
                    + "edit or a restore, or the part does not exist.", nullable = true) @Nullable String saveId) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code key} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Part {
            Objects.requireNonNull(key, "key");
        }
    }

    /**
     * Parts read from a document.
     *
     * @param summary     the document
     * @param dataVersion the data version of every returned content
     * @param head        the head, or {@code null} if it was not asked for
     * @param parts       the parts read, sorted by key
     * @param absent      the keys asked for that name no part
     * @param omitted     the keys left out to keep the answer within its budget
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PartsRead", description = "The head and the parts a read asked for.")
    public record Read(
            @Schema(description = "The document.") @NotNull DocumentViews.Summary summary,
            @Schema(description = "The data version of every returned content, the module's current one.",
                    example = "1") int dataVersion,
            @Schema(description = "The head; null if the read did not ask for it.", nullable = true)
            @Nullable Head head,
            @ArraySchema(arraySchema = @Schema(description = "The parts read, sorted by key."))
            @NotNull @Unmodifiable List<Part> parts,
            @ArraySchema(arraySchema = @Schema(description = "The keys asked for that name no part; their revision "
                    + "is 0.")) @NotNull @Unmodifiable List<String> absent,
            @ArraySchema(arraySchema = @Schema(description = "The keys asked for that were left out because the "
                    + "answer reached 8 MiB of part content; ask for them again."))
            @NotNull @Unmodifiable List<String> omitted) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a component other than {@code head} is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Read {
            Objects.requireNonNull(summary, "summary");
            parts = List.copyOf(parts);
            absent = List.copyOf(absent);
            omitted = List.copyOf(omitted);
        }
    }

    /**
     * A new head in a save.
     *
     * @param content      the new head
     * @param baseRevision the head's revision the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HeadChange", description = "A new head, based on the head's revision the client read.")
    public record HeadChange(
            @Schema(description = "The new head in the current data version; the module checks it.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable JsonNode content,
            @Schema(description = "The head's revision the change is based on, a whole JSON number.", example = "9",
                    implementation = Long.class, requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable JsonNode baseRevision) {
    }

    /**
     * A new content of one part in a save.
     *
     * @param key          the part's key
     * @param content      the new content, or JSON {@code null} to remove the part
     * @param baseRevision the part's revision the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PartChange", description = "A new content of one part, based on the part's revision the client "
            + "read.")
    public record PartChange(
            @Schema(description = "The part's key.", example = "grid/ground/0,0",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String key,
            @Schema(description = "The new part in the current data version, which the module checks; JSON null "
                    + "removes the part. The property must be present.", nullable = true,
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable JsonNode content,
            @Schema(description = "The part's revision the change is based on, a whole JSON number; 0 for a part the "
                    + "client believes absent.", example = "12", implementation = Long.class,
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable JsonNode baseRevision) {
    }

    /**
     * The body of a request that saves parts.
     *
     * @param dataVersion the data version of the content
     * @param head        the new head, or {@code null} to leave it
     * @param parts       the parts to save
     * @param saveId      the id the client gives this save, or {@code null} for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SaveParts", description = "Saves the head and some parts of a document stored in parts.")
    public record SaveRequest(
            @Schema(description = "The data version the content is in, a whole JSON number; the module's current "
                    + "one.", example = "1", implementation = Integer.class,
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable JsonNode dataVersion,
            @Schema(description = "The new head; absent to leave the head.", nullable = true)
            @Nullable HeadChange head,
            @ArraySchema(arraySchema = @Schema(description = "The parts to save, each key once, at most 1024."))
            @Nullable List<PartChange> parts,
            @Schema(description = "An id the client chooses for this save: 1 to 64 of the characters A-Z, a-z, 0-9, "
                    + "- and _, such as a UUID. One id names one save: choose a new one whenever what is sent "
                    + "changes, and send the same one when the same save is sent again because its answer never "
                    + "arrived. The head and each part keep the id of the save that last wrote them, and the "
                    + "document that of the save that produced its current version. A head or part this id wrote "
                    + "last counts as written: it is not checked against its base revision and not written again, "
                    + "and neither is the removal of a part that is absent while the document's current version "
                    + "comes from this id. A save whose every change was stored already is answered 200 with what "
                    + "is stored and raises no version.", nullable = true,
                    example = "0c9c3a2e-51f2-4d0e-9d3c-0d6f1a0f8a11") @Nullable String saveId) {
    }

    /**
     * The outcome of a save or a restore.
     *
     * @param summary      the document after it
     * @param headRevision the head's revision after it
     * @param head         the head as stored, or {@code null} if the save sent none and the restore left it
     * @param parts        every part the request named, as stored after it
     * @param headSaveId   the id its client gave the save that last changed the head, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PartsSaved", description = "What a save or a restore of parts stored.")
    public record Saved(
            @Schema(description = "The document after the save.") @NotNull DocumentViews.Summary summary,
            @Schema(description = "The head's revision after the save, also when the save left the head.",
                    example = "13") long headRevision,
            @Schema(description = "The head as stored; null if the save sent none.", nullable = true)
            @Nullable JsonNode head,
            @ArraySchema(arraySchema = @Schema(description = "Every part the save named, sorted by key, as stored "
                    + "after it; a removed part has null content and revision 0."))
            @NotNull @Unmodifiable List<Part> parts,
            @Schema(description = "The id its client gave the save that last changed the head; null if that save "
                    + "had no id or something else changed the head last.", nullable = true)
            @Nullable String headSaveId) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component other than {@code head} is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Saved {
            Objects.requireNonNull(summary, "summary");
            parts = List.copyOf(parts);
        }
    }

    /**
     * The body of a request that restores parts as they were at a time.
     *
     * @param at  the time to go back to
     * @param key the part to restore, or {@code null} for the head and every part
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RestoreParts", description = "Restores one part, or the whole document, as it was at a time.")
    public record RestoreRequest(
            @Schema(description = "The time to go back to, not more than a minute in the future and not older "
                    + "than the history keeps.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Instant at,
            @Schema(description = "The part to restore; absent to restore the head and every part.",
                    example = "grid/ground/0,0", nullable = true) @Nullable String key) {
    }

    /**
     * The body of a request that searches the objects of a document stored in parts.
     *
     * @param kind   the object kind to search
     * @param query  the text to find
     * @param layers the layers to search, or {@code null} for every layer
     * @param limit  the most results, a whole JSON number, or {@code null} for 50
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ObjectSearchRequest", description = "Searches the objects of one object kind of a document "
            + "stored in parts by name, class and display name.")
    public record ObjectSearchRequest(
            @Schema(description = "The name of an object kind of the document's type, the first segment of its "
                    + "bucket keys.", example = "objects", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String kind,
            @Schema(description = "The text to find, 1 to 100 characters and not blank; surrounding white space is "
                    + "ignored. An object matches when its name, its class (type), its name in words or its display "
                    + "name (the text property displayName, display_name, title or label) contains the text, both "
                    + "Unicode normalized and case folded.", example = "chest",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String query,
            @ArraySchema(arraySchema = @Schema(description = "The layers to search, at most 256 layer ids; absent "
                    + "for every layer of the kind, however many there are; empty for none.", nullable = true))
            @Nullable List<String> layers,
            @Schema(description = "The most results, 1 to 200; 50 if absent.", example = "50", nullable = true,
                    implementation = Integer.class) @Nullable JsonNode limit) {
    }

    /**
     * One object a search found: what a list of found objects shows.
     *
     * @param layer       the layer the object lies in
     * @param id          the object's id
     * @param name        the object's name, or {@code null}
     * @param type        the object's class, or {@code null}
     * @param displayName the object's display name, or {@code null}
     * @param x           the anchor's x
     * @param y           the anchor's y
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ObjectSearchResult", description = "One object a search found, with what a list of found "
            + "objects shows; read the bucket for the whole object.")
    public record ObjectSearchResult(
            @Schema(description = "The layer the object lies in.", example = "collisions") @NotNull String layer,
            @Schema(description = "The object's id, unique in its layer.",
                    example = "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f") @NotNull String id,
            @Schema(description = "The object's name as written, at most 255 characters; null when it has none.",
                    example = "chimney_market_inn", nullable = true) @Nullable String name,
            @Schema(description = "The object's class, the field type, at most 255 characters; null when it has "
                    + "none.", example = "door", nullable = true) @Nullable String type,
            @Schema(description = "The object's display name: the first non-blank text property displayName, "
                    + "display_name, title or label, at most 255 characters; null when it has none.",
                    example = "Market inn", nullable = true) @Nullable String displayName,
            @Schema(description = "The x of the object's anchor.", example = "1520.0") double x,
            @Schema(description = "The y of the object's anchor.", example = "640.0") double y) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ObjectSearchResult {
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * The objects a search found.
     *
     * @param results   the objects by layer, then by id
     * @param truncated whether more objects match than the limit let through
     * @param version   the document version the search answers
     * @param skipped   the number of buckets of the searched layers that could not be read in full
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ObjectSearch", description = "The objects a search found.")
    public record ObjectSearch(
            @ArraySchema(arraySchema = @Schema(description = "The objects, at most the limit, by layer id and then "
                    + "by object id, character by character."))
            @NotNull @Unmodifiable List<ObjectSearchResult> results,
            @Schema(description = "Whether more objects match than the limit let through; narrow the query or the "
                    + "layers to see them.") boolean truncated,
            @Schema(description = "The document version the answer was computed at; a client whose document has "
                    + "another version searches again.", example = "42") long version,
            @Schema(description = "The number of buckets of the searched layers whose content, or some of whose "
                    + "objects, could not be read; their unreadable objects are never found. The server log names "
                    + "them.", example = "0") int skipped) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if {@code results} is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ObjectSearch {
            results = List.copyOf(results);
        }
    }
}
