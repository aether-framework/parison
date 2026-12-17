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

package de.splatgames.parison.server.common.web;

import java.net.URI;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The typed problems of the document protocol: each names, in the problem document's {@code type}, why a document
 * request conflicts with the server's state, so a client can react without parsing the detail sentence.
 *
 * <p>Every type is a URN {@code urn:parison:problem:<name>}. The names are part of the protocol the browser's
 * document store relies on; a name never changes once released, and a new kind of conflict gets a new constant.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ApiException#conflict(ProblemType, String)
 */
public enum ProblemType {

    /**
     * The version a change was based on is outdated: someone else changed the resource since. The client re-reads,
     * merges and tries again.
     */
    VERSION_CONFLICT("version-conflict", "Version conflict"),

    /**
     * The stored document, or the content a client sent, is in another data version than the installed module's
     * current one. The client must not merge across data versions; it keeps its changes and reloads the editor.
     */
    DATA_VERSION("data-version", "Data version mismatch"),

    /**
     * The module's data fixes failed to migrate the document, or produced content the module itself rejects.
     */
    MIGRATION_FAILED("migration-failed", "Migration failed"),

    /**
     * The module the document belongs to is not installed, is turned off in the project, or failed to load.
     */
    MODULE_MISSING("module-missing", "Module missing"),

    /**
     * The action changes how the account signs in and needs a recent proof that the person at the browser is its
     * owner. The client asks for the password, an authenticator code or a passkey at
     * {@code /api/v1/session/confirm} and sends the action again.
     */
    CONFIRM_IDENTITY("confirm-identity", "Confirm it is you"),

    /**
     * No invitation or reset link has the token: it was mistyped, copied incompletely, or its account was deleted
     * with it. The client asks the sender for a new link.
     */
    LINK_UNKNOWN("link-unknown", "Unknown link"),

    /**
     * The invitation or reset link was used already; a link works once. The client signs in, or asks for a new link.
     */
    LINK_USED("link-used", "Link used"),

    /**
     * The invitation or reset link was replaced by a newer one or taken back. The client uses the newest link, or asks
     * for a new one.
     */
    LINK_CANCELED("link-canceled", "Link canceled"),

    /**
     * The invitation or reset link has expired. The client asks for a new link.
     */
    LINK_EXPIRED("link-expired", "Link expired"),

    /**
     * The account an invitation or reset link leads into is disabled. The client asks an administrator.
     */
    LINK_DISABLED("link-disabled", "Account disabled"),

    /**
     * The link no longer fits its account: an invitation whose account has joined already, or a reset link into an
     * account that has not joined yet. The client signs in, or uses the invitation link.
     */
    LINK_MISMATCH("link-mismatch", "Link does not fit the account"),

    /**
     * A folder or document of that name is in the folder already; names are compared ignoring case. The client asks
     * for another name.
     */
    NAME_TAKEN("name-taken", "Name taken"),

    /**
     * The project already holds the one document of a type a project holds once, in the project or in its trash.
     * Nothing was stored. The member {@code keysTaken} lists the holder: {@code document} and {@code documentName} if
     * the writer may read it, and {@code inTrash}. The client offers to open that document instead of creating one.
     */
    ONE_PER_PROJECT("one-per-project", "Only one per project"),

    /**
     * The change would put a folder or document deeper or on a longer exported path than the project's limits allow.
     * The client names the limit; a project administrator can lift the limits.
     */
    PATH_LIMIT("path-limit", "Beyond the path limits"),

    /**
     * A folder cannot move into itself or a folder below it. The client reloads the tree, since a concurrent move
     * may have caused it.
     */
    MOVE_CYCLE("move-cycle", "Folder inside itself"),

    /**
     * A module's format wrote other files than the shape it declares, so an export cannot place them. The client
     * suggests another format for the document type; the module needs a fix.
     */
    FORMAT_MISMATCH("format-mismatch", "Format writes other files than it declares"),

    /**
     * An upload meant as files to bring in is a project archive exported by Parison. The client offers the archive
     * import instead, which restores the project with everything Parison keeps.
     */
    PARISON_ARCHIVE("parison-archive", "A Parison archive"),

    /**
     * An upload meant as a project archive has no {@code project.json} at its top, so it holds files from elsewhere
     * rather than a project exported by Parison. The client offers bringing the files in instead.
     */
    NOT_PARISON_ARCHIVE("not-parison-archive", "Not a Parison archive"),

    /**
     * Several modules recognize a file of an import and the request did not say which one takes it. The client asks
     * the person to choose.
     */
    CHOICE_NEEDED("choice-needed", "A choice is needed"),

    /**
     * Two formats chosen for one document type would write their files at the same path in an archive, such as two
     * one-file formats with the same extension or two formats that each write a directory. The client keeps one of
     * them chosen and names the other as the reason.
     */
    FORMAT_COLLISION("format-collision", "Formats would write the same path"),

    /**
     * A file is larger than the server's limit for one file. The detail names the limit; the client says how large a
     * file may be.
     */
    FILE_TOO_LARGE("file-too-large", "File too large"),

    /**
     * A file starts like an image but its header cannot be read: it ends inside the header, or the header breaks the
     * format. The client asks for the file to be saved again by the program that made it.
     */
    IMAGE_INVALID("image-invalid", "Unreadable image"),

    /**
     * An image is larger than the server's limits in pixels, per side or in frames, as its header says before any
     * of it is decoded. The detail names the limit.
     */
    IMAGE_TOO_LARGE("image-too-large", "Image too large"),

    /**
     * An image carries something else besides: bytes after the image's end, a ZIP archive at its end, or markup at
     * its start. Such a file can be read as two formats, so it is refused as an image.
     */
    IMAGE_POLYGLOT("image-polyglot", "Image with more than an image"),

    /**
     * A sound is longer than a sound may be, as its structure says before any of it is played. The detail names the
     * limit.
     */
    SOUND_TOO_LONG("sound-too-long", "Sound too long"),

    /**
     * A document stored in parts is too large to be handled whole: read whole, exported, replaced whole or restored
     * whole. The detail names the bound; the client reads, saves and restores the document part by part.
     */
    TOO_LARGE("too-large", "Too large to handle whole"),

    /**
     * A whole replace of a document stored in parts lacks parts the document has, and did not say it means to remove
     * them. The client saves changed parts part by part; a tool that holds the whole content replaces it on purpose
     * with {@code parts=replace} and {@code If-Match}.
     */
    PARTS_REMOVED("parts-removed", "Save would remove parts"),

    /**
     * A file cannot be deleted because documents use it. The member {@code files} lists each such file with the
     * documents the person sees that use it; it lists none when they see none of them. An owner or administrator may
     * delete it anyway with {@code force}, which leaves those references pointing at nothing.
     */
    FILE_IN_USE("file-in-use", "File in use"),

    /**
     * A document cannot be deleted because others are built on it, as characters are on the archetype they inherit
     * from. The member {@code documents} lists each such document with those the person sees that are built on it and
     * what would become of each. Sending the deletion again with {@code confirmedUsers}, the ids of all of them,
     * deletes it and lets each keep what it was given; nobody can confirm documents they do not see or may not change.
     */
    DOCUMENT_IN_USE("document-in-use", "Document in use"),

    /**
     * A write of a module's document changes values the writer may not change, such as a text in a language their
     * access leaves out. Nothing was stored. The member {@code refused} lists every refused change, in the order the
     * write held them: {@code {"path": "/entries/{0193}/texts/ja/text"}} for a value of a whole document or of the
     * head, {@code {"part": "grid/ground/3,-2", "objectId": null}} for a part. The client keeps the person's values of
     * those places, marked as not allowed, and saves the rest again.
     */
    WRITE_REFUSED("write-refused", "Not allowed here"),

    /**
     * The module of a document refused a write because it breaks a rule of the document, such as removing or renaming
     * a string another document owns, or because it takes a key of a row the writer does not see. The detail is the
     * module's sentence for the person. Nothing was stored; sending the same content again is refused again.
     */
    EDIT_REFUSED("edit-refused", "Refused by the document's rules"),

    /**
     * The person must first agree to the current version of one or more of the operator's legal documents. The member
     * {@code pending} lists them as {@code {"slug": "terms", "label": "2026-12"}}. The client reads
     * {@code GET /api/v1/legal/agreements/pending}, shows the texts and sends the agreement; the legal, sign-in and
     * session endpoints stay open meanwhile.
     */
    LEGAL_AGREEMENT_REQUIRED("legal-agreement-required", "Agreement required"),

    /**
     * An agreement named a version or a text that is not the current one: the operator published a new version, or
     * the text shown differs from the stored one. Nothing was recorded. The member {@code current} lists the current
     * versions of the named documents as {@code {"slug": "terms", "label": "2026-12"}}; the client reloads the
     * pending texts and asks again.
     */
    LEGAL_STALE("legal-stale", "Legal text changed"),

    /**
     * A version of a legal document cannot be published. Nothing changed. The member {@code errors} lists every
     * reason as {@code {"code": "UNRESOLVED_PLACEHOLDER", "language": "de", "message": "..."}}, the language absent
     * for a reason that concerns the whole version.
     */
    LEGAL_PUBLISH_INVALID("legal-publish-invalid", "Version cannot be published"),

    /**
     * A save, a deletion or a publication of a legal document's draft named texts that are not the stored ones:
     * somebody else saved or published the draft meanwhile. Nothing changed. The member {@code current} is the
     * version as it is now, with its texts and its {@code revision}; the client shows both texts, and repeats the
     * request with that revision when the person decides for theirs. When the deletion of a whole document is
     * refused, the member is {@code currentDocument} instead: the document with all its drafts.
     */
    LEGAL_DRAFT_STALE("legal-draft-stale", "Draft changed meanwhile"),

    /**
     * The request names a person in the header {@code X-Parison-Person}, and the session belongs to somebody else who
     * signed in in the same browser meanwhile. Nothing was read or changed, and the answer ({@code 401}) stays the
     * same until the named person signs in again; the client keeps what it wanted to send for that person.
     */
    OTHER_PERSON("other-person", "Someone else is signed in");

    /**
     * The prefix of every type URI.
     */
    public static final String PREFIX = "urn:parison:problem:";

    /**
     * The name after {@link #PREFIX}.
     */
    @NotNull
    private final String suffix;

    /**
     * The problem document's title for this type.
     */
    @NotNull
    private final String title;

    /**
     * Creates a constant.
     *
     * @param suffix the name after {@link #PREFIX}
     * @param title  the problem document's title
     */
    ProblemType(@NotNull final String suffix, @NotNull final String title) {
        this.suffix = Objects.requireNonNull(suffix, "suffix");
        this.title = Objects.requireNonNull(title, "title");
    }

    /**
     * Returns the type URI the problem document carries.
     *
     * @return for example {@code urn:parison:problem:version-conflict}
     */
    @NotNull
    public URI uri() {
        return URI.create(PREFIX + this.suffix);
    }

    /**
     * Returns the short summary of the kind of problem, the same for every occurrence.
     *
     * @return for example {@code Version conflict}
     */
    @NotNull
    public String title() {
        return this.title;
    }
}
