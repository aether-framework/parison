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

package de.splatgames.parison.server.content.archive.web.v1;

import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import de.splatgames.parison.server.common.names.PathProblem;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.archive.dto.ArchiveViews;
import de.splatgames.parison.server.content.archive.service.ArchiveService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exports projects at {@code POST /api/v1/projects/{projectId}/export} and imports archives at
 * {@code POST /api/v1/projects/import}.
 *
 * <p>See {@link ArchiveService} for the rules. Neither direction holds an archive in memory: an export is streamed
 * from its temporary file, which is removed once the response is written, and an import's body is streamed into a
 * temporary file, removed when the import ends. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Archives", description = "Exporting projects as ZIP archives and importing them.")
@RestController
public class ArchiveController {

    /**
     * The media type of archives.
     */
    static final String ZIP = "application/zip";

    /**
     * The response header that names each contribution an export left out because it failed, as
     * {@code <contributor> <extension point>}, one header value per contribution.
     */
    static final String SKIPPED_HEADER = "Parison-Skipped-Contribution";

    /**
     * The response header that names each format an export left out for documents it refused, one header value per
     * format and reason, form-encoded.
     */
    static final String REFUSED_HEADER = "Parison-Refused-Format";

    /**
     * The response header that counts the refused documents the export did not list in {@link #REFUSED_HEADER}.
     */
    static final String REFUSED_OMITTED_HEADER = "Parison-Refused-Format-Omitted";

    /**
     * The most values of {@link #REFUSED_HEADER} one export sends, which keeps its headers small.
     */
    static final int MAX_REFUSALS = 8;

    /**
     * The most document ids one value of {@link #REFUSED_HEADER} lists.
     */
    static final int MAX_REFUSED_DOCUMENTS = 10;

    /**
     * Exports and imports.
     */
    @NotNull
    private final ArchiveService archives;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the temporary file an import's body is streamed into.
     */
    @NotNull
    private final TemporaryFiles temporary;

    /**
     * Creates the controller.
     *
     * @param archives    exports and imports
     * @param currentUser returns the account of the current request
     * @param temporary   creates the temporary file an import's body is streamed into
     * @throws NullPointerException if an argument is {@code null}
     */
    public ArchiveController(@NotNull final ArchiveService archives,
                             @NotNull final CurrentUser currentUser,
                             @NotNull final TemporaryFiles temporary) {
        this.archives = Objects.requireNonNull(archives, "archives");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.temporary = Objects.requireNonNull(temporary, "temporary");
    }

    /**
     * Exports a project.
     *
     * @param projectId the project id
     * @param body      the format per document type, or no body for the defaults
     * @return the archive as a download, streamed from its temporary file
     */
    @NotNull
    @Operation(summary = "Exports a project as a ZIP archive", description = "Every member may export. Each "
            + "document type goes out in the formats the project's export settings name (GET /api/v1/projects/"
            + "{projectId}/export-profile); a type the settings do not name goes out in its first format. The body "
            + "may override the settings for this export: formats picks one format per document type, keyed "
            + "<module>:<type>, with \"none\" for only Parison's own data, and profile picks a list of formats per "
            + "type, with an empty list for only Parison's own data. A format another module contributes to a type "
            + "is offered while the project uses that module; the settings leave it out quietly while the project "
            + "does not, and the body may not name it then. The same project always gives the same bytes. Every "
            + "export is recorded in the export log (GET /api/v1/exports) with the user, whether an API token was "
            + "used and its name, and the formats used per document type.\n\n"
            + "The archive mirrors the project's folder tree as the exporting person sees it; folders and documents "
            + "hidden from them are left out entirely. Layout (archive format version 2):\n"
            + "- project.json: the project, its modules, its folders (id, parent, name, path) and its documents (id, "
            + "module, type, name, folder, data version, format, files), each list ordered by id;\n"
            + "- .parison/documents/<id>.json: Parison's own data of each document, which an import reads;\n"
            + "- .parison/folders/<id>.json: who may see and change a restricted folder (teams by name, people by "
            + "username), only in an export by an owner or administrator of the project;\n"
            + "- <folders>/<name>.<extension>: a document whose format writes one file; <folders>/<name>/...: one "
            + "whose format writes several. A document that goes out in several formats has one such path per "
            + "format, and project.json lists each format with its files. Folder and document names are escaped "
            + "for Windows, macOS and Linux "
            + "(< > : \" | ? * and control characters become _, trailing dots and spaces are dropped, reserved "
            + "names such as CON get a trailing _). Two entries of one folder that would share a path, compared "
            + "case-insensitively, are kept apart by \" (2)\", \" (3)\" in id order, before the extension; "
            + "project.json and .parison at the top are Parison's own and are never taken;\n"
            + "- <folders>/: an empty directory entry for a folder with nothing below it.\n"
            + "While the project keeps its path limits (GET /api/v1/projects/{projectId}/path-limits), the export "
            + "is refused if anything in it is nested too deep or has too long a path.")
    @ApiResponse(responseCode = "200", description = "The archive.",
            content = @Content(mediaType = ZIP, schema = @Schema(type = "string", format = "binary")),
            headers = {@Header(name = SKIPPED_HEADER, description = "One value per contribution of another module "
                    + "that failed while the formats wrote and is missing from the format files, as \"<contributor "
                    + "module id> <extension point id>\", for example \"acme.npc core.translation/export-columns@1\"; "
                    + "a contributed format that failed is named \"<contributor module id> <module>/<type>/<format>\", "
                    + "for example \"glazz.engine core.map/map/glazz-world\", and its files are missing. Absent if "
                    + "every contribution worked. Parison's own data in the archive is complete either way.",
                    schema = @Schema(type = "string")),
            @Header(name = REFUSED_HEADER, description = "One value per format that refused documents for one "
                    + "reason, before writing (GET /api/v1/projects/{projectId}/export-refusals lists the same) or "
                    + "while it wrote; that format's files of those documents are missing, everything else is written. "
                    + "Each value is form-encoded (application/x-www-form-urlencoded, UTF-8) with the members type "
                    + "(<module>:<type>), format, contributor (absent for a format of the type's own module), count "
                    + "(the refused documents), documents (up to 10 document ids, separated by spaces), instead (a "
                    + "format of the type to choose instead, if the module names one the project offers), reason (the "
                    + "module's own words) and reason.<language tag> per translation, for example \"type=core.map%3Amap"
                    + "&format=glazz2d-world&contributor=core.glazz2d&count=1&documents=0199...&instead=tmx&reason="
                    + "The+Glazz2D+world+needs+an+orthogonal+map%3B+this+map+is+isometric.&reason.de=...\". At most 8 "
                    + "values; absent if no format refused a document.", schema = @Schema(type = "string")),
            @Header(name = REFUSED_OMITTED_HEADER, description = "The number of refused documents beyond those "
                    + REFUSED_HEADER + " lists. Absent if it lists them all.",
                    schema = @Schema(type = "integer"))})
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "409", description = "A document cannot be read, or (type format-mismatch) a "
            + "format of the type's own module wrote other files than it declares.")
    @ApiResponse(responseCode = "422", description = "A format choice names an unknown type or format, a format "
            + "whose contributing module the project does not use, or one type in formats and in profile; or (type "
            + "format-collision) two formats of one type would write the same path, such as two with the same file "
            + "extension; or (type path-limit) the project keeps its path limits and something to export breaks "
            + "them; the detail lists up to 20 of them by exported path. " + PathProblem.MEMBERS)
    @PostMapping(path = "/api/v1/projects/{projectId}/export", produces = ZIP)
    public ResponseEntity<Resource> export(@Parameter(description = "The project id.") @NotNull
                                           @PathVariable("projectId")
                                           final UUID projectId,
                                           @Nullable @RequestBody(required = false)
                                           final ArchiveViews.ExportRequest body) {
        final Map<String, String> formats = body == null ? null : body.formats();
        final Map<String, List<String>> profile = body == null ? null : body.profile();
        final ArchiveService.Export export = this.archives.export(projectId, formats, profile,
                this.currentUser.require(), this.currentUser.apiTokenName());
        final ResponseEntity.BodyBuilder answer;
        try {
            answer = ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                            .filename(export.fileName()).build().toString())
                    .contentType(MediaType.parseMediaType(ZIP))
                    .contentLength(export.size());
            for (final ArchiveService.Skipped skipped : export.skippedContributions()) {
                answer.header(SKIPPED_HEADER, skipped.contributor() + " " + skipped.point());
            }
            final RefusedHeader refused = refusedHeader(export.refused());
            for (final String value : refused.values()) {
                answer.header(REFUSED_HEADER, value);
            }
            if (refused.omitted() > 0) {
                answer.header(REFUSED_OMITTED_HEADER, Integer.toString(refused.omitted()));
            }
        } catch (final RuntimeException exception) {
            export.close();
            throw exception;
        }
        return answer.body(new InputStreamResource(export.openRemovingOnClose()));
    }

    /**
     * Lists the formats that cannot write a document of a project, before anyone exports.
     *
     * @param projectId the project id
     * @return the refusals, by document id
     */
    @NotNull
    @Operation(summary = "Lists the formats that cannot write a document of a project", description = "Every member "
            + "may read it. Each format a document type offers in the project, its own module's and those other "
            + "modules contribute, may say before an export that it cannot write a document, in words people read and "
            + "with a format to choose instead; this lists those answers for the documents the user sees, chosen in "
            + "the export settings or not, so the settings can show them beside the format. An export leaves the "
            + "refusing format's files of such a document out and names it in its Parison-Refused-Format header. A "
            + "format may also refuse only while it writes; the export's header then names it, and this list does "
            + "not. Only the formats that can refuse are asked, so the list is quick for types whose formats never "
            + "refuse.")
    @ApiResponse(responseCode = "200", description = "The refusals, ordered by document id and then by the type's "
            + "order of formats; empty if every format writes every document.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @GetMapping(path = "/api/v1/projects/{projectId}/export-refusals", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<ArchiveViews.FormatRefusal> refusals(@Parameter(description = "The project id.") @NotNull
                                                     @PathVariable("projectId")
                                                     final UUID projectId) {
        return this.archives.refusals(projectId, this.currentUser.require()).stream()
                .map(refused -> new ArchiveViews.FormatRefusal(refused.type(), refused.format(),
                        refused.contributor(), refused.document(), refused.documentName(), new ModuleInfo.Localized(
                        refused.reason().text(), refused.reason().translations()), refused.instead().orElse(null)))
                .toList();
    }

    /**
     * Imports an archive as a new project.
     *
     * @param name    the name of the new project, or {@code null} for the name in the archive
     * @param request the request whose body is the archive
     * @return the new project, with its location
     */
    @NotNull
    @Operation(summary = "Imports an archive as a new project", description = "The body is a ZIP archive exported "
            + "by Parison. The importer becomes the owner. Only project.json and .parison/ are read; the format "
            + "files are for other tools. Every module of the archive must be installed; documents are migrated and "
            + "checked, and any problem aborts the whole import.\n\n"
            + "The folders are recreated with their names, and each document lands in its folder. Ids are kept where "
            + "this server does not know them yet (an archive restored on another server), and new ones are given "
            + "otherwise (the same archive imported twice). Names that clash in a folder get \" (2)\", \" (3)\"; "
            + "the result's notes name them. A restricted folder stays restricted; of the teams and people it "
            + "admits, those without a role in the new project are left out with a note, so only the project's "
            + "owners and administrators reach it until someone names them again. If the exported project had "
            + "lifted its path limits, the new one lifts them too; otherwise an archive beyond the limits is "
            + "refused with the list.\n\n"
            + "An archive of format version 1, written before folders, is upgraded on import: each document lands "
            + "in a folder named after its module, and in a subfolder named after its type where the module has "
            + "several types.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(mediaType = ZIP,
                    schema = @Schema(type = "string", format = "binary"))))
    @ApiResponse(responseCode = "201", description = "The new project; the Location header points to it.")
    @ApiResponse(responseCode = "413", description = "The archive is larger than 1 GiB.")
    @ApiResponse(responseCode = "422", description = "The archive is not valid (including folders that sit in "
            + "folders it does not list or inside each other, and invalid names), needs modules that are not "
            + "installed, or a document is invalid; or (type path-limit) it keeps the path limits and breaks them, "
            + "with up to 20 places listed by exported path; or (type not-parison-archive) it has no project.json "
            + "at its top, so it holds files from elsewhere, which the import of files brings in. "
            + PathProblem.MEMBERS)
    @PostMapping(path = "/api/v1/projects/import", consumes = ZIP, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ArchiveViews.Imported> importArchive(
            @Parameter(description = "The name of the new project; the archive's project name if absent.")
            @Nullable @RequestParam(name = "name", required = false) final String name,
            @NotNull final HttpServletRequest request) {
        this.currentUser.require();
        final ArchiveService.Imported imported;
        try (TemporaryFile archive = this.readLimited(request)) {
            imported = this.archives.importArchive(archive, name, this.currentUser.require());
        }
        final UUID id = imported.project().id();
        return ResponseEntity.created(URI.create("/api/v1/projects/" + id))
                .body(new ArchiveViews.Imported(id, imported.project().name(), imported.documents(),
                        imported.folders(), imported.notes()));
    }

    /**
     * Streams the request body into a temporary file, up to the archive limit.
     *
     * @param request the request
     * @return the body's file; the caller closes it
     * @throws ApiException         with status 413 if the body is larger than the limit
     * @throws UncheckedIOException if the body cannot be read
     */
    @NotNull
    private TemporaryFile readLimited(@NotNull final HttpServletRequest request) {
        final TemporaryFile archive;
        try (InputStream input = request.getInputStream()) {
            archive = this.temporary.copy(input, ArchiveService.MAX_ARCHIVE_BYTES);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        if (archive.size() > ArchiveService.MAX_ARCHIVE_BYTES) {
            archive.close();
            throw ApiException.tooLarge("The archive is larger than " + ArchiveService.MAX_ARCHIVE_BYTES + " bytes");
        }
        return archive;
    }

    /**
     * Encodes an export's refusals for {@link #REFUSED_HEADER}: one value per type, format and reason, with up to
     * {@value #MAX_REFUSED_DOCUMENTS} document ids each, and at most {@value #MAX_REFUSALS} values.
     *
     * @param refused the export's refusals, in order
     * @return the header values, and the number of refused documents they leave out
     */
    @NotNull
    static RefusedHeader refusedHeader(@NotNull final List<ArchiveService.Refused> refused) {
        final Map<List<Object>, List<ArchiveService.Refused>> groups = new LinkedHashMap<>();
        for (final ArchiveService.Refused each : refused) {
            groups.computeIfAbsent(Arrays.asList(each.type(), each.format(), each.contributor(), each.reason(),
                    each.instead()), key -> new ArrayList<>()).add(each);
        }
        final List<String> values = new ArrayList<>();
        int omitted = 0;
        for (final List<ArchiveService.Refused> group : groups.values()) {
            if (values.size() == MAX_REFUSALS) {
                omitted += group.size();
                continue;
            }
            final ArchiveService.Refused first = group.getFirst();
            final StringJoiner value = new StringJoiner("&");
            value.add(member("type", first.type())).add(member("format", first.format()));
            if (first.contributor() != null) {
                value.add(member("contributor", first.contributor()));
            }
            value.add(member("count", Integer.toString(group.size())));
            final List<ArchiveService.Refused> listed = group.subList(0, Math.min(group.size(), MAX_REFUSED_DOCUMENTS));
            omitted += group.size() - listed.size();
            value.add(member("documents", String.join(" ", listed.stream().map(each -> each.document().toString())
                    .toList())));
            first.instead().ifPresent(instead -> value.add(member("instead", instead)));
            value.add(member("reason", first.reason().text()));
            first.reason().translations().forEach((tag, text) -> value.add(member("reason." + tag, text)));
            values.add(value.toString());
        }
        return new RefusedHeader(List.copyOf(values), omitted);
    }

    /**
     * Encodes one member of a form-encoded value.
     *
     * @param name  the member's name
     * @param value the member's value
     * @return {@code name=value}, both encoded
     */
    @NotNull
    private static String member(@NotNull final String name, @NotNull final String value) {
        return URLEncoder.encode(name, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * The values of {@link #REFUSED_HEADER} for one export.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param values  the header values, one per format and reason
     * @param omitted the number of refused documents the values do not list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record RefusedHeader(@NotNull List<String> values, int omitted) {

        /**
         * Copies the values.
         *
         * @throws NullPointerException if {@code values} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        RefusedHeader {
            values = List.copyOf(values);
        }
    }
}
