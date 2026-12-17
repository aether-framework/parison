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

package de.splatgames.parison.server.content.reference.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The response bodies of the reference endpoints, and the members of the problems that name references.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.reference.web.v1.ReferenceController
 */
public final class ReferenceViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private ReferenceViews() {
    }

    /**
     * A document that refers to something, as the person asking sees it.
     *
     * @param id       the document id
     * @param module   its module id
     * @param type     its document type's name
     * @param name     its name
     * @param folder   its folder, or {@code null} at the top
     * @param location the folder names from the top down, joined by " › "; empty at the top
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ReferencingDocument", description = "A document that refers to something, one the person asking "
            + "sees.")
    public record User(
            @Schema(description = "The document id.") @NotNull UUID id,
            @Schema(description = "The document's module.", example = "core.map") @NotNull String module,
            @Schema(description = "The document's type.", example = "map") @NotNull String type,
            @Schema(description = "The document's name.", example = "Sonnenbach") @NotNull String name,
            @Schema(description = "The folder it sits in; null at the top of the project.", nullable = true)
            @Nullable UUID folder,
            @Schema(description = "Where it sits: the folder names from the top down, joined by \" › \"; empty at the "
                    + "top.", example = "Maps › Chapter 1") @NotNull String location) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code folder} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public User {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(location, "location");
        }
    }

    /**
     * Where something is used, as far as the person asking may know.
     *
     * @param inUse     whether any document uses it, seen by the person or not
     * @param documents the documents the person sees that use it, each once, by name; empty when they see none
     * @param inTrash   whether a document in the trash, which an undo may bring back, uses it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Uses", description = "Where something is used. Only documents the person asking sees are named; "
            + "when documents they do not see use a file, inUse is true and nothing else is said about those, not "
            + "even how many there are. For a module's own kind, inUse is true only when the person sees a document "
            + "that uses it, or when hidden ones keep them from deleting a document they could delete otherwise.")
    public record Uses(
            @Schema(description = "Whether any document uses it, including documents the person does not see.")
            boolean inUse,
            @ArraySchema(arraySchema = @Schema(description = "The documents the person sees that use it, each once, "
                    + "ordered by name."))
            @NotNull @Unmodifiable List<User> documents,
            @Schema(description = "Whether a deleted document that an undo may still bring back uses it.")
            boolean inTrash) {

        /**
         * Copies the list.
         *
         * @throws NullPointerException if {@code documents} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Uses {
            documents = List.copyOf(documents);
        }
    }

    /**
     * A file a deletion refuses to delete because documents use it, as a member of a {@code file-in-use} problem.
     *
     * @param id        the file id
     * @param name      the file's name
     * @param documents the documents the person sees that use it; empty when they see none of them
     * @param inTrash   whether a document in the trash, which an undo may bring back, uses it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FileInUse", description = "A file a deletion refuses to delete because documents use it.")
    public record InUse(
            @Schema(description = "The file id.") @NotNull UUID id,
            @Schema(description = "The file's name.", example = "forest_terrain.png") @NotNull String name,
            @ArraySchema(arraySchema = @Schema(description = "The documents the person sees that use the file; empty "
                    + "when they see none of them."))
            @NotNull @Unmodifiable List<User> documents,
            @Schema(description = "Whether a deleted document that an undo may still bring back uses the file.")
            boolean inTrash) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public InUse {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            documents = List.copyOf(documents);
        }
    }

    /**
     * What becomes of a document when one it is built on is deleted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "HolderOutcome", description = "KEEPS: it takes over what it was given and stays as it is. LOSES: "
            + "its reference points at nothing afterwards. LOCKED: the person may not change it, so the deletion is "
            + "refused.")
    public enum Outcome {

        /**
         * It takes over what it was given.
         */
        KEEPS,

        /**
         * Its reference points at nothing afterwards.
         */
        LOSES,

        /**
         * The person may not change it, so the deletion is refused.
         */
        LOCKED
    }

    /**
     * A document built on another one that a deletion would take.
     *
     * @param document the document
     * @param outcome  what would become of it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DocumentHolder", description = "A document built on another one that a deletion would take.")
    public record Holder(
            @Schema(description = "The document.") @NotNull User document,
            @Schema(description = "What would become of it.") @NotNull Outcome outcome) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Holder {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(outcome, "outcome");
        }
    }

    /**
     * A document a deletion refuses to delete because others are built on it, as a member of a
     * {@code document-in-use} problem.
     *
     * @param id      the document id
     * @param name    its name
     * @param module  its module
     * @param type    its type
     * @param holders the documents the person sees that are built on it
     * @param others  whether documents the person does not see are built on it too
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DocumentInUse", description = "A document a deletion refuses to delete because others are built "
            + "on it.")
    public record Held(
            @Schema(description = "The document id.") @NotNull UUID id,
            @Schema(description = "The document's name.", example = "Elder") @NotNull String name,
            @Schema(description = "The document's module.", example = "core.npc") @NotNull String module,
            @Schema(description = "The document's type.", example = "archetype") @NotNull String type,
            @ArraySchema(arraySchema = @Schema(description = "The documents the person sees that are built on it, "
                    + "with what would become of each."))
            @NotNull @Unmodifiable List<Holder> holders,
            @Schema(description = "Whether documents the person does not see are built on it too; their number is not "
                    + "told, and they cannot be confirmed.")
            boolean others) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Held {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(type, "type");
            holders = List.copyOf(holders);
        }
    }

    /**
     * A layer a change of a document would drop although documents refer to objects on it, as a member of an
     * {@code edit-refused} problem.
     *
     * @param kind      the name of the part kind that holds the objects
     * @param layer     the layer's id in the document's head
     * @param documents the documents the person sees that refer to the layer's objects, at least one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UsedLayer", description = "A layer that has to stay because documents refer to objects on it.")
    public record UsedLayer(
            @Schema(description = "The name of the part kind that holds the objects.", example = "objects")
            @NotNull String kind,
            @Schema(description = "The layer's id in the document's head.") @NotNull String layer,
            @ArraySchema(arraySchema = @Schema(description = "The documents the person sees that refer to objects on "
                    + "the layer, each once, ordered by name; at least one."))
            @NotNull @Unmodifiable List<User> documents) {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public UsedLayer {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(layer, "layer");
            documents = List.copyOf(documents);
        }
    }

    /**
     * The new size of an image that documents show, in the answer of a replacement or a restore.
     *
     * @param width          the width before, or {@code null} if it was no image
     * @param height         the height before, or {@code null}
     * @param newWidth       the width now, or {@code null} if it is no image now
     * @param newHeight      the height now, or {@code null}
     * @param documents      the documents the person sees that show the file's current revision; empty when they see
     *                       none of them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SizeChange", description = "The file's image changed its width or height, and documents show the "
            + "file's current revision, so what they draw from it may no longer fit. Documents that pin an earlier "
            + "revision are not concerned.")
    public record SizeChange(
            @Schema(description = "The width in pixels before; null if it was no image.", nullable = true,
                    example = "256") @Nullable Integer width,
            @Schema(description = "The height in pixels before; null if it was no image.", nullable = true,
                    example = "256") @Nullable Integer height,
            @Schema(description = "The width in pixels now; null if it is no image now.", nullable = true,
                    example = "512") @Nullable Integer newWidth,
            @Schema(description = "The height in pixels now; null if it is no image now.", nullable = true,
                    example = "256") @Nullable Integer newHeight,
            @ArraySchema(arraySchema = @Schema(description = "The documents the person sees that show the file's "
                    + "current revision, ordered by name; empty when they see none of them."))
            @NotNull @Unmodifiable List<User> documents) {

        /**
         * Copies the list.
         *
         * @throws NullPointerException if {@code documents} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SizeChange {
            documents = List.copyOf(documents);
        }
    }

    /**
     * A reference a document holds, as the person reading the document may know it.
     *
     * @param kind     the reference's kind: {@code asset} for a file, {@code <module>/<name>} for a module's kind
     * @param target   the id of what it points at
     * @param revision the revision a file reference pins, or {@code null}
     * @param part     where in the document it sits: empty for a document stored whole, {@code @head} or a part key
     * @param path     the JSON Pointer of the reference inside that content
     * @param status   {@code available}, {@code not-available} or {@code unknown}
     * @param name     the file's name when the file is available, else {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Reference", description = "A reference a document holds. A file reference is available when the "
            + "file exists and the person sees it; a file that does not exist and a file the person does not see are "
            + "both not-available, the same way, since a reference never grants access. References of modules' own "
            + "kinds are unknown: the module that defines them says whether they resolve.")
    public record Reference(
            @Schema(description = "The reference's kind.", example = "asset") @NotNull String kind,
            @Schema(description = "The id of what it points at.") @NotNull String target,
            @Schema(description = "The revision a file reference pins; null when it follows the current revision.",
                    nullable = true) @Nullable Integer revision,
            @Schema(description = "Where in the document it sits: empty for a document stored whole, @head for the "
                    + "head of a document stored in parts, else the part's key.") @NotNull String part,
            @Schema(description = "The JSON Pointer of the reference inside that content.", example = "/image")
            @NotNull String path,
            @Schema(description = "Whether the person can follow it.", allowableValues = {"available", "not-available",
                "unknown"}) @NotNull String status,
            @Schema(description = "The file's name when the file is available; null otherwise.", nullable = true)
            @Nullable String name) {
    }

    /**
     * A reference to a file the person cannot reach, in a document they see.
     *
     * @param document the document
     * @param target   the file id it points at
     * @param part     where in the document it sits
     * @param path     the JSON Pointer inside that content
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UnavailableReference", description = "A reference to a file that does not exist or that the person "
            + "does not see, in a document they see. A file deleted with force leaves such references behind.")
    public record Unavailable(
            @Schema(description = "The document that holds the reference.") @NotNull User document,
            @Schema(description = "The file id it points at.") @NotNull String target,
            @Schema(description = "Where in the document it sits: empty, @head or a part key.") @NotNull String part,
            @Schema(description = "The JSON Pointer inside that content.", example = "/image") @NotNull String path) {
    }
}
