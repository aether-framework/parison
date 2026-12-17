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

package de.splatgames.parison.server.platform.releases.web.v1;

import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.EntityTags;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.modules.dto.IllustrationView;
import de.splatgames.parison.server.platform.modules.service.ModuleMapper;
import de.splatgames.parison.server.platform.releases.dto.ReleaseViews;
import de.splatgames.parison.server.platform.releases.service.News;
import de.splatgames.parison.server.platform.releases.service.ReleaseOwner;
import de.splatgames.parison.server.platform.releases.service.ReleaseOwners;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the changelog of Parison and its active modules at {@code GET /api/v1/releases}, one owner's at
 * {@code GET /api/v1/releases/{owner}}, and the pictures releases show: screenshot files at
 * {@code GET /api/v1/releases/{owner}/screenshots/{file}}, clip files and their posters at
 * {@code GET /api/v1/releases/{owner}/clips/{file}}, and Parison's own illustrations at
 * {@code GET /api/v1/releases/shell/illustrations/{name}}.
 *
 * <p>Every signed-in person may read all of it: the changelog shows everything, and the page of news and the
 * changelog page pick what concerns the person. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see News
 */
@Tag(name = "Releases", description = "What changed in Parison and its modules, and the pictures that show it.")
@RestController
@RequestMapping(path = "/api/v1/releases", produces = MediaType.APPLICATION_JSON_VALUE)
public class ReleaseController {

    /**
     * How long a screenshot file is cached when its address names its content.
     */
    private static final Duration IMMUTABLE = Duration.ofDays(365);

    /**
     * Builds the changelog.
     */
    @NotNull
    private final News news;

    /**
     * The owners and their pictures.
     */
    @NotNull
    private final ReleaseOwners owners;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param news        builds the changelog
     * @param owners      the owners and their pictures
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReleaseController(@NotNull final News news,
                             @NotNull final ReleaseOwners owners,
                             @NotNull final CurrentUser currentUser) {
        this.news = Objects.requireNonNull(news, "news");
        this.owners = Objects.requireNonNull(owners, "owners");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns the changelog of Parison and every active module.
     *
     * @param project the project in which to mark what concerns the person, or {@code null}
     * @return Parison first, then the active modules by id
     */
    @NotNull
    @Operation(summary = "Returns the changelog of Parison and its modules",
            description = "Returns every release of Parison (owner 'shell') and of every active module, newest first, "
                    + "with every highlight and entry whomever it concerns, as the full changelog shows them. With "
                    + "project, each entry says in concernsYou whether it concerns the signed-in person there: false "
                    + "for a module turned off in the project, for an entry whose audience is not theirs, and for "
                    + "everything but entries for everyone when they only view the project. Show those under 'Also "
                    + "in this version' rather than hiding them.")
    @ApiResponse(responseCode = "200", description = "The changelog.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "A project is given that does not exist or the person cannot "
            + "reach.")
    @GetMapping
    public List<ReleaseViews.Owner> changelog(
            @Parameter(description = "A project the person is in, to mark what concerns them there.")
            @Nullable @RequestParam(name = "project", required = false) final UUID project) {
        return this.news.changelog(project, this.currentUser.require());
    }

    /**
     * Returns the changelog of one owner.
     *
     * @param owner   {@code shell} or a module id
     * @param project the project in which to mark what concerns the person, or {@code null}
     * @return the changelog
     */
    @NotNull
    @Operation(summary = "Returns the changelog of Parison or of one module",
            description = "The same as GET /api/v1/releases for one owner: 'shell' for Parison, or the id of an "
                    + "active module. A module's own interface links here for 'What's new in this module'.")
    @ApiResponse(responseCode = "200", description = "The changelog.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "No active module has the id, or a project is given that does "
            + "not exist or the person cannot reach.")
    @GetMapping("/{owner}")
    public ReleaseViews.Owner owner(
            @Parameter(description = "'shell' or a module id.", example = "acme.tilemap")
            @NotNull @PathVariable("owner") final String owner,
            @Parameter(description = "A project the person is in, to mark what concerns them there.")
            @Nullable @RequestParam(name = "project", required = false) final UUID project) {
        return this.news.changelog(owner, project, this.currentUser.require());
    }

    /**
     * Returns one screenshot file.
     *
     * @param owner       {@code shell} or a module id
     * @param file        the file name, for example {@code place-many.de.png}
     * @param version     the content hash the address names, or {@code null}
     * @param ifNoneMatch the entity tags the client holds, or {@code null}
     * @return the file, or {@code 304 Not Modified}
     * @throws ApiException with status 404 if the owner is not running or has no such checked file
     */
    @NotNull
    @Operation(summary = "Returns one screenshot file of a release",
            description = "Returns a PNG or WebP file that Parison or an active module ships, checked by its content "
                    + "when it loaded: a still picture of at most 2880 by 1800 pixels. Take the address from "
                    + "screenshot.variants[].url of a release entry: it names the file's content with v, so the "
                    + "answer may be cached for a year; without v, or with an outdated one, it is revalidated with "
                    + "its entity tag. The answer forbids content sniffing.")
    @ApiResponse(responseCode = "200", description = "The file.", content = {
        @Content(mediaType = "image/png", schema = @Schema(type = "string", format = "binary")),
        @Content(mediaType = "image/webp", schema = @Schema(type = "string", format = "binary"))})
    @ApiResponse(responseCode = "304", description = "The client holds the file already; no body.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "The owner is not running, or ships no checked file of that "
            + "name.")
    @GetMapping(path = "/{owner}/screenshots/{file}", produces = {"image/png", "image/webp",
        MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<byte[]> screenshot(
            @Parameter(description = "'shell' or a module id.", example = "acme.tilemap")
            @NotNull @PathVariable("owner") final String owner,
            @Parameter(description = "The file name.", example = "place-many.de.png")
            @NotNull @PathVariable("file") final String file,
            @Parameter(description = "The content hash from the listed address.")
            @Nullable @RequestParam(name = "v", required = false) final String version,
            @Parameter(description = "Entity tags the client holds.", in = ParameterIn.HEADER)
            @Nullable @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) final String ifNoneMatch) {
        this.currentUser.require();
        final ReleaseOwner.File served = this.owners.find(owner).map(found -> found.files().get(file)).orElse(null);
        if (served == null) {
            throw ApiException.notFound(owner + " ships no screenshot " + file + "; take the address from "
                    + "screenshot.variants[].url of a release entry");
        }
        final String tag = EntityTags.quote("s" + served.tag());
        final CacheControl cache = served.tag().equals(version)
                ? CacheControl.maxAge(IMMUTABLE).cachePrivate().immutable() : CacheControl.noCache().cachePrivate();
        if (EntityTags.matches(ifNoneMatch, tag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tag).cacheControl(cache).build();
        }
        return ResponseEntity.ok().eTag(tag).cacheControl(cache)
                .contentType(MediaType.parseMediaType(served.screenshot().format().mediaType()))
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(file).build().toString())
                .body(served.screenshot().bytes());
    }

    /**
     * Returns one clip file or poster.
     *
     * @param owner       {@code shell} or a module id
     * @param file        the file name, for example {@code animate-tiles.de.webm} or
     *                    {@code animate-tiles.de.poster.webp}
     * @param version     the content hash the address names, or {@code null}
     * @param ifNoneMatch the entity tags the client holds, or {@code null}
     * @return the file, a range of it, or {@code 304 Not Modified}
     * @throws ApiException with status 404 if the owner is not running or has no such checked file
     */
    @NotNull
    @Operation(summary = "Returns one clip file or poster of a release",
            description = "Returns a silent WebM or MP4 clip, or its PNG or WebP poster, that Parison or an active "
                    + "module ships, checked by its content when it loaded: one video track without sound, 16:10, "
                    + "at most 20 seconds and 6 MiB. Take the address from clip.variants[].url or "
                    + "clip.variants[].poster of a release entry: it names the file's content with v, so the answer "
                    + "may be cached for a year; without v, or with an outdated one, it is revalidated with its "
                    + "entity tag. A Range header asks for part of the file, as video players do. The answer forbids "
                    + "content sniffing.")
    @ApiResponse(responseCode = "200", description = "The file.", content = {
        @Content(mediaType = "video/webm", schema = @Schema(type = "string", format = "binary")),
        @Content(mediaType = "video/mp4", schema = @Schema(type = "string", format = "binary")),
        @Content(mediaType = "image/png", schema = @Schema(type = "string", format = "binary")),
        @Content(mediaType = "image/webp", schema = @Schema(type = "string", format = "binary"))})
    @ApiResponse(responseCode = "206", description = "The range of the file the Range header asked for.")
    @ApiResponse(responseCode = "304", description = "The client holds the file already; no body.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "The owner is not running, or ships no checked file of that "
            + "name.")
    @ApiResponse(responseCode = "416", description = "The Range header asks for bytes the file does not have.")
    @GetMapping(path = "/{owner}/clips/{file}", produces = {"video/webm", "video/mp4", "image/png", "image/webp",
        MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<Resource> clip(
            @Parameter(description = "'shell' or a module id.", example = "acme.tilemap")
            @NotNull @PathVariable("owner") final String owner,
            @Parameter(description = "The file name.", example = "animate-tiles.de.webm")
            @NotNull @PathVariable("file") final String file,
            @Parameter(description = "The content hash from the listed address.")
            @Nullable @RequestParam(name = "v", required = false) final String version,
            @Parameter(description = "Entity tags the client holds.", in = ParameterIn.HEADER)
            @Nullable @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) final String ifNoneMatch) {
        this.currentUser.require();
        final ReleaseOwner.ClipFile served = this.owners.find(owner).map(found -> found.clipFiles().get(file))
                .orElse(null);
        if (served == null) {
            throw ApiException.notFound(owner + " ships no clip file " + file + "; take the address from "
                    + "clip.variants[].url or clip.variants[].poster of a release entry");
        }
        final String tag = EntityTags.quote("c" + served.tag());
        final CacheControl cache = served.tag().equals(version)
                ? CacheControl.maxAge(IMMUTABLE).cachePrivate().immutable() : CacheControl.noCache().cachePrivate();
        if (EntityTags.matches(ifNoneMatch, tag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tag).cacheControl(cache).build();
        }
        return ResponseEntity.ok().eTag(tag).cacheControl(cache)
                .contentType(MediaType.parseMediaType(served.mediaType()))
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(file).build().toString())
                .body(new ByteArrayResource(served.bytes()));
    }

    /**
     * Returns one illustration of a running owner, Parison's own included.
     *
     * @param owner       {@code shell} or a module id
     * @param name        the illustration name
     * @param ifNoneMatch the entity tags the client holds, or {@code null}
     * @return the illustration, or {@code 304 Not Modified}
     * @throws ApiException with status 404 if the owner is not running or has no such checked illustration
     */
    @NotNull
    @Operation(summary = "Returns one illustration of Parison or of a module",
            description = "Returns a checked illustration in the format of GET /api/v1/modules/{id}/illustrations/"
                    + "{name}. Parison's own illustrations, which its releases show, are served only here, under the "
                    + "owner 'shell'; a module's are served here too. The answer carries an entity tag; send it in "
                    + "If-None-Match to revalidate.")
    @ApiResponse(responseCode = "200", description = "The illustration.")
    @ApiResponse(responseCode = "304", description = "The client holds the illustration already; no body.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "The owner is not running, or has no illustration of that "
            + "name.")
    @GetMapping("/{owner}/illustrations/{name}")
    public ResponseEntity<IllustrationView> illustration(
            @Parameter(description = "'shell' or a module id.", example = "shell")
            @NotNull @PathVariable("owner") final String owner,
            @Parameter(description = "The illustration name.", example = "sign-in")
            @NotNull @PathVariable("name") final String name,
            @Parameter(description = "Entity tags the client holds.", in = ParameterIn.HEADER)
            @Nullable @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) final String ifNoneMatch) {
        this.currentUser.require();
        final Illustration illustration = this.owners.find(owner).map(found -> found.illustrations().get(name))
                .orElse(null);
        if (illustration == null) {
            throw ApiException.notFound(owner + " has no illustration " + name);
        }
        final IllustrationView view = ModuleMapper.illustration(owner, illustration);
        final String tag = EntityTags.quote("i" + Integer.toHexString(view.hashCode()));
        if (EntityTags.matches(ifNoneMatch, tag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tag).cacheControl(CacheControl.noCache())
                    .build();
        }
        return ResponseEntity.ok().eTag(tag).cacheControl(CacheControl.noCache()).body(view);
    }
}
