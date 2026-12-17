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

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The request and response bodies of the document endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.document.web.v1.DocumentController
 */
public final class DocumentViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private DocumentViews() {
    }

    /**
     * A document without its content, as lists return it.
     *
     * @param id          the document id
     * @param module      the id of the module that owns the document type
     * @param type        the document type name within the module
     * @param name        the name users see
     * @param dataVersion the data version the content is stored in
     * @param updatedAt   when the document was last changed
     * @param updatedBy   who last changed the document, with the agent that changed it for them, or {@code null} if
     *                    nobody is recorded
     * @param version     the version to send with a change
     * @param progress    the progress the module reports for the content, empty if it reports none
     * @param work        the open work the module reports for the content, empty if nothing is open or it reports
     *                    none
     * @param folder      the folder the document sits in, or {@code null} at the top of the project
     * @param location    where the document sits, for people; empty at the top
     * @param saveId      the id its client gave the save that produced {@code version}, or {@code null} if that save
     *                    had none or something else produced the version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DocumentSummary", description = "A document without its content.")
    public record Summary(
            @Schema(description = "The document id.") @NotNull UUID id,
            @Schema(description = "The module that owns the document type.", example = "acme.quests")
            @NotNull String module,
            @Schema(description = "The document type within the module.", example = "table") @NotNull String type,
            @Schema(description = "The name users see.", example = "Main table") @NotNull String name,
            @Schema(description = "The data version the content is stored in; older documents are migrated when "
                    + "they are read.", example = "1") int dataVersion,
            @Schema(description = "When the document was last changed; migrating stored content to a newer data "
                    + "version counts as a change.") @NotNull Instant updatedAt,
            @Schema(description = "Who last created, changed or renamed the document, also through an API token or "
                    + "an archive import, with the agent that made the change for that person; absent for documents "
                    + "changed before users were recorded.", nullable = true)
            @Nullable AccountViews.UserReference updatedBy,
            @Schema(description = "The version to send with a change.", example = "0") long version,
            @ArraySchema(arraySchema = @Schema(description = "How far the document is, as the module counts it: "
                    + "one facet per thing it counts, in the module's order. Empty if the document type reports no "
                    + "progress or its module is not installed. Each facet reads \"done of total\"; a facet with "
                    + "total 0 has nothing to do."))
            @NotNull @Unmodifiable List<Progress> progress,
            @ArraySchema(arraySchema = @Schema(description = "What is left to do in the document, as counts of the "
                    + "work queues its document type declares in the module list (documents[].queues), in the "
                    + "module's order. Only counts above 0 are listed, so an empty list means nothing is open, or "
                    + "the document type reports no work, or its module is not installed. A queue appears at most "
                    + "once per scope; a count without scope is for the whole document."))
            @NotNull @Unmodifiable List<Work> work,
            @Schema(description = "The folder the document sits in; null at the top of the project. The folders "
                    + "are listed by GET /api/v1/projects/{projectId}/folders.", nullable = true)
            @Nullable UUID folder,
            @Schema(description = "Where the document sits, for people: the names of its folders from the top "
                    + "down, joined by ' › '; empty at the top. Meant to be shown, for example beside a name that "
                    + "repeats in another folder, and never parsed; use folder to find the folder.",
                    example = "Chapters › 01 Harbor") @NotNull String location,
            @Schema(description = "The id its client gave the save that produced this version (saveId of the save "
                    + "request); null if that save had no id or something else produced the version, such as a "
                    + "rename, a move, a live edit or a restore of parts. A client that got no answer to a save "
                    + "finds its own id here while its save is the latest change.", nullable = true,
                    example = "0c9c3a2e-51f2-4d0e-9d3c-0d6f1a0f8a11") @Nullable String saveId) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if {@code id}, {@code module}, {@code type}, {@code name},
         *                              {@code updatedAt}, {@code progress}, {@code work} or {@code location} is
         *                              {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Summary {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(updatedAt, "updatedAt");
            progress = List.copyOf(Objects.requireNonNull(progress, "progress"));
            work = List.copyOf(Objects.requireNonNull(work, "work"));
            Objects.requireNonNull(location, "location");
        }
    }

    /**
     * How much of one work queue is open in a document.
     *
     * @param queue the id of the queue, as the document type declares it
     * @param scope the part of the document the count is for, or {@code null} for the whole document
     * @param count how many items are open, at least 1
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "WorkCount", description = "How much of one work queue is open in a document, in the whole "
            + "document or in one part of it.")
    public record Work(
            @Schema(description = "The id of the queue; its name and state are in the module list, under the "
                    + "document type's queues.", example = "unplaced-spawns") @NotNull String queue,
            @Schema(description = "The part of the document the count is for, such as a language or a map region. "
                    + "Left out when the count is for the whole document.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable Scope scope,
            @Schema(description = "How many items of the queue are open; at least 1.", example = "2") int count) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code queue} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Work {
            Objects.requireNonNull(queue, "queue");
        }

        /**
         * Describes a count.
         *
         * @param count the count
         * @return the description
         */
        @NotNull
        public static Work of(@NotNull final WorkCount count) {
            return new Work(count.queue(), count.scope().map(scope -> new Scope(scope.kind(), scope.id()))
                    .orElse(null), count.count());
        }
    }

    /**
     * Where in a document a work count sits.
     *
     * @param kind how to show {@code id}
     * @param id   a BCP 47 language tag for {@code LANGUAGE}, a name to show as written for {@code PLAIN}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "WorkScope", description = "The part of a document a work count is for: a language, or a plain "
            + "name such as a map region or a chapter.")
    public record Scope(
            @Schema(description = "How to show the id, as for progress facets. LANGUAGE: the id is a BCP 47 "
                    + "language tag; show the name of the language, and match it against the person's language "
                    + "focus. PLAIN: show the id as written. More kinds may follow; show an unknown kind like PLAIN.",
                    example = "PLAIN") @NotNull ProgressFacet.Kind kind,
            @Schema(description = "The language tag or the plain name.", example = "Cave") @NotNull String id) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Scope {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * One facet of a document's progress.
     *
     * @param kind  how to show {@code id}
     * @param id    a BCP 47 language tag for {@code LANGUAGE}, a name to show as written for {@code PLAIN}
     * @param done  how many items are done, at most {@code total}
     * @param total how many items there are
     * @param breakdown how many items are in each state; empty, and left out of the response, if the module reports
     *                  none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProgressFacet", description = "One measured part of a document's progress: done of total items.")
    public record Progress(
            @Schema(description = "How to show the id. LANGUAGE: the id is a BCP 47 language tag; show the name of "
                    + "the language in the user's interface language (for example with Intl.DisplayNames), falling "
                    + "back to the tag. PLAIN: show the id as written. More kinds may follow; show an unknown kind "
                    + "like PLAIN.", example = "LANGUAGE") @NotNull ProgressFacet.Kind kind,
            @Schema(description = "The language tag or the plain name; unique per kind within a document.",
                    example = "ja") @NotNull String id,
            @Schema(description = "How many items are done; between 0 and total.", example = "298") int done,
            @Schema(description = "How many items there are; at least 0.", example = "340") int total,
            @Schema(description = "How many items are in each state: MISSING (nothing exists yet), IN_PROGRESS "
                    + "(started, not finished or not confirmed), ATTENTION (was finished, something around it "
                    + "changed), PROBLEM (breaks a rule of the module), DONE (nothing left to do). States with no "
                    + "item are left out. When present, the counts add up to total and DONE equals done. Absent "
                    + "if the module reports no breakdown; then only done and total are known. More states may "
                    + "follow; show an unknown state like ATTENTION.",
                    example = "{\"DONE\": 298, \"IN_PROGRESS\": 12, \"MISSING\": 30}")
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            @NotNull @Unmodifiable Map<ProgressState, Integer> breakdown) {

        /**
         * Validates the components and copies the breakdown.
         *
         * @throws NullPointerException if {@code kind}, {@code id} or {@code breakdown} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Progress {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(id, "id");
            final Map<ProgressState, Integer> ordered = new EnumMap<>(ProgressState.class);
            ordered.putAll(Objects.requireNonNull(breakdown, "breakdown"));
            breakdown = Collections.unmodifiableMap(ordered);
        }

        /**
         * Describes a facet.
         *
         * @param facet the facet
         * @return the description
         */
        @NotNull
        public static Progress of(@NotNull final ProgressFacet facet) {
            return new Progress(facet.kind(), facet.id(), facet.done(), facet.total(), facet.breakdown());
        }
    }

    /**
     * A document with its content.
     *
     * @param summary the document without content
     * @param content the content in the current data version
     * @param parts   {@code head} when the content of a document stored in parts holds its head alone, {@code null}
     *                when it is whole
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Document", description = "A document with its content in the current data version.")
    public record Document(
            @Schema(description = "The document.") @NotNull Summary summary,
            @Schema(description = "The content as the module encodes it.") @NotNull JsonNode content,
            @Schema(description = "\"head\" when the document is stored in parts and the read asked for its head "
                    + "alone: the content is {\"head\": ..., \"parts\": {}}, and the parts are read with the parts "
                    + "endpoints. Absent when the content is whole.", allowableValues = "head")
            @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable String parts) {

        /**
         * Creates a document with its whole content.
         *
         * @param summary the document without content
         * @param content the content in the current data version
         */
        public Document(@NotNull final Summary summary, @NotNull final JsonNode content) {
            this(summary, content, null);
        }
    }

    /**
     * The body of a request that creates a document.
     *
     * @param module the module that owns the document type
     * @param type   the document type name within the module
     * @param name   the document name
     * @param folder the folder to create it in, or {@code null} for the top of the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreateDocument", description = "Creates a document with the initial content of its type.")
    public record Create(
            @Schema(description = "The module that owns the document type; the project must use it.",
                    example = "acme.quests", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String module,
            @Schema(description = "The document type within the module.", example = "table",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String type,
            @Schema(description = "The name: 1 to 100 characters, no white space at either end, no control "
                    + "characters, no / or \\, not only dots; unique in its folder across folders and documents of "
                    + "every type, ignoring case.", example = "Main table",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String name,
            @Schema(description = "The folder to create the document in; absent or null for the top of the project.",
                    nullable = true) @Nullable UUID folder) {

        /**
         * Creates the body of a request for a document at the top of the project.
         *
         * @param module the module that owns the document type
         * @param type   the document type name within the module
         * @param name   the document name
         */
        public Create(@Nullable final String module, @Nullable final String type, @Nullable final String name) {
            this(module, type, name, null);
        }
    }

    /**
     * The body of a request that renames or moves a document, or both at once.
     *
     * @param name    the new name, or {@code null} to keep it
     * @param folder  the new folder: absent to stay, JSON {@code null} for the top, or a folder id
     * @param version the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeDocument", description = "Renames a document, moves it into another folder, or both, as one "
            + "change.")
    public record Change(
            @Schema(description = "The new name, under the rules of CreateDocument.name; absent to keep the name.",
                    nullable = true, example = "Harbor dialogue") @Nullable String name,
            @Schema(description = "Where to move the document: absent to leave it where it is, null for the top of "
                    + "the project, or the id of a folder.", nullable = true, implementation = UUID.class)
            @Nullable JsonNode folder,
            @Schema(description = "The version the client read; the change fails with 409 "
                    + "urn:parison:problem:version-conflict if it is outdated.", example = "0",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Long version) {
    }

    /**
     * The body of a request that replaces the content of a document.
     *
     * @param content     the new content in the current data version
     * @param version     the version the change is based on
     * @param dataVersion the data version {@code content} is in
     * @param saveId      the id the client gives this save, or {@code null} for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReplaceContent", description = "Replaces the content of a document, based on the version the "
            + "client read.")
    public record ReplaceContent(
            @Schema(description = "The new content in the current data version; the module checks it. null counts "
                    + "as missing.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable JsonNode content,
            @Schema(description = "The version the client read, a whole JSON number; the change fails with 409 "
                    + "urn:parison:problem:version-conflict if it is outdated.", example = "0",
                    implementation = Long.class, requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable JsonNode version,
            @Schema(description = "The data version the content is in, a whole JSON number. It must be the "
                    + "installed module's current data version, the dataVersion of the document the client read; "
                    + "otherwise the change fails with 409 urn:parison:problem:data-version.", example = "1",
                    implementation = Integer.class, requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable JsonNode dataVersion,
            @Schema(description = "An id the client chooses for this save: 1 to 64 of the characters A-Z, a-z, 0-9, "
                    + "- and _, such as a UUID. One id names one save: choose a new one whenever the content to "
                    + "send changes, and send the same one when the same save is sent again because its answer "
                    + "never arrived. The document keeps the id of the save that produced its current version "
                    + "(DocumentSummary.saveId). A save whose id is that id was stored already: it is answered 200 "
                    + "with the document as it is, whatever version it names, and stores nothing.", nullable = true,
                    example = "0c9c3a2e-51f2-4d0e-9d3c-0d6f1a0f8a11") @Nullable String saveId) {
    }

    /**
     * The body of a request that brings content forward to the current data version of its document type.
     *
     * @param content     the content to migrate
     * @param dataVersion the data version {@code content} is in
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "MigrationRequest", description = "Content of a document's type in an older or the current data "
            + "version, to be brought forward to the current one.")
    public record MigrationRequest(
            @Schema(description = "The content to migrate; null counts as missing.",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable JsonNode content,
            @Schema(description = "The data version the content is in, a whole JSON number: at least 1 and at most "
                    + "the installed module's current data version.", example = "1",
                    implementation = Integer.class, requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable JsonNode dataVersion) {
    }

    /**
     * Content brought forward to the current data version, as the migrations endpoint returns it.
     *
     * @param content     the migrated content in the module's canonical encoding
     * @param dataVersion the data version of {@code content}, the module's current one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "MigrationResponse", description = "Content in the current data version of its document type; "
            + "nothing is stored.")
    public record MigrationResponse(
            @Schema(description = "The migrated content in the module's canonical encoding.") @NotNull JsonNode content,
            @Schema(description = "The data version of the content, the installed module's current one.",
                    example = "2") int dataVersion) {
    }
}
