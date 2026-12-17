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

package de.splatgames.parison.server.platform.modules.web.v1;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.EntityTags;
import de.splatgames.parison.server.platform.modules.dev.ModuleDevUi;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleIcon;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the files of module UIs at {@code GET /modules/{id}/{version}/{*path}}, and each module's own icon at
 * {@code GET /modules/{id}/icon/{stamp}.svg}.
 *
 * <h2>Lookup</h2>
 * A file is found only by its exact path in the module's in-memory {@link UiBundle}: the module must be active with a
 * UI, {@code version} must be the bundle's {@linkplain UiBundle#stamp() stamp} (for a jar the module version and a
 * fingerprint of its files, such as {@code 0.1.0-5d1c9e07}; in development mode the current {@code dev-<millis>}),
 * and {@code path} must be one of its files. Nothing is resolved against a directory, so no form of
 * path traversal can reach another file. Request paths with an encoded dot, slash or backslash, a backslash or a NUL
 * are refused before the lookup. Every miss is a {@code 404} problem document.
 *
 * <p>A module's icon is found the same way: the module must be active with an icon of its own, checked when it was
 * scanned (see {@link ModuleIcon}), and the file name must be the icon's stamp, the first eight hexadecimal digits of
 * its SHA-256 hash, with {@code .svg}. The literal segment {@code icon} takes precedence over a UI stamp, which always
 * starts with a version or {@code dev-}.
 *
 * <h2>Headers</h2>
 * <ul>
 *   <li>{@code Content-Type} from a fixed table per extension; {@code X-Content-Type-Options: nosniff}.</li>
 *   <li>{@code Cache-Control: private, max-age=31536000, immutable} for a jar's files, whose URLs change with every
 *       change of any file, because the stamp carries the files' fingerprint; {@code no-store} in development
 *       mode.</li>
 *   <li>{@code ETag} with the file's SHA-256 hash in Subresource Integrity form; a matching {@code If-None-Match}
 *       gets {@code 304 Not Modified}.</li>
 *   <li>{@code Cross-Origin-Resource-Policy: same-origin}.</li>
 *   <li>{@code Content-Disposition: inline}, so Spring's protection against reflected file downloads does not add a
 *       made-up file name; the files are fixed content of the module, never reflected input.</li>
 *   <li>For every file that is not a script, {@code Content-Security-Policy: sandbox; default-src 'none';
 *       style-src 'unsafe-inline'}, so an SVG opened on its own cannot run script with the user's session. Icons
 *       carry it too, with the same caching, entity tag and other headers as a jar's files.</li>
 * </ul>
 * The path {@code /modules/} belongs to this controller; the shell never uses it for its own routes. It requires an
 * authenticated user, like the API.
 *
 * <p>The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UiBundle
 */
@Tag(name = "Module assets", description = "The files of the modules' browser UIs.")
@RestController
public class ModuleAssetController {

    /**
     * The cache policy of a jar's files: kept for a year, never revalidated.
     */
    static final String IMMUTABLE = "private, max-age=31536000, immutable";

    /**
     * The cache policy of files served from a development folder.
     */
    static final String NO_STORE = "no-store";

    /**
     * The content security policy of every file that is not a script.
     */
    static final String SANDBOX = "sandbox; default-src 'none'; style-src 'unsafe-inline'";

    /**
     * Encoded forms that never belong in the path of a UI file, in lower case.
     */
    private static final String[] REFUSED_ENCODINGS = {"%2e", "%2f", "%5c", "%00"};

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The UIs served from development folders.
     */
    @NotNull
    private final ModuleDevUi devUi;

    /**
     * Creates the controller.
     *
     * @param registry the installed modules
     * @param devUi    the UIs served from development folders
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleAssetController(@NotNull final ModuleRegistry registry, @NotNull final ModuleDevUi devUi) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.devUi = Objects.requireNonNull(devUi, "devUi");
    }

    /**
     * Sends one file of a module's UI.
     *
     * @param id          the module id
     * @param version     the bundle's stamp
     * @param path        the file's path below the UI directory, with a leading slash
     * @param ifNoneMatch the entity tags the client holds, or {@code null}
     * @param request     the request, for its raw path
     * @return the file, or {@code 304 Not Modified}
     */
    @NotNull
    @Operation(summary = "Returns a file of a module's UI", description = "Returns one file of the browser UI of an "
            + "active module, found by its exact path; the shell loads a module's entry from the URL in the module "
            + "list's ui.entry, and the entry loads its chunks and assets relative to it. The version segment is the "
            + "UI's stamp: for a jar the module version and the first eight hexadecimal digits of a SHA-256 hash "
            + "over its files, such as 0.1.0-5d1c9e07, and in development mode the current dev-<millis> stamp; any "
            + "other segment is not found, so a client that holds old URLs learns that the module changed. Files of "
            + "a jar are cached for a year as immutable, files of a development folder never. The entity tag is the "
            + "file's SHA-256 hash in Subresource Integrity form, and a matching If-None-Match gets 304. Files that "
            + "are not scripts carry a sandbox content security policy. HEAD is supported.")
    @ApiResponse(responseCode = "200", description = "The file.")
    @ApiResponse(responseCode = "304", description = "The client holds the file already; no body.")
    @ApiResponse(responseCode = "401", description = "The request is not authenticated.")
    @ApiResponse(responseCode = "206", description = "The requested byte range of the file.")
    @ApiResponse(responseCode = "404", description = "The module is not active, has no UI, has another stamp, or "
            + "has no file at that path.")
    @GetMapping(path = "/modules/{id}/{version}/{*path}")
    public ResponseEntity<Resource> file(@Parameter(description = "The module id.", example = "acme.quests")
                                         @NotNull @PathVariable("id") final String id,
                                         @Parameter(description = "The UI's stamp: the module version and the "
                                                 + "fingerprint of its files, or the dev-<millis> stamp in "
                                                 + "development mode.", example = "0.1.0-5d1c9e07")
                                         @NotNull @PathVariable("version") final String version,
                                         @Parameter(description = "The file's path in the module's UI.",
                                                 example = "entry-3f2a1b9c.js")
                                         @NotNull @PathVariable("path") final String path,
                                         @Parameter(description = "Entity tags the client holds.",
                                                 in = ParameterIn.HEADER)
                                         @Nullable @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false)
                                         final String ifNoneMatch,
                                         @NotNull final HttpServletRequest request) {
        final String relative = path.startsWith("/") ? path.substring(1) : path;
        if (refused(request.getRequestURI()) || !ModuleId.isValid(id)) {
            throw notFound(id, version, relative);
        }
        final UiBundle bundle = this.registry.find(ModuleId.of(id)).map(this.devUi::uiOf).orElse(null);
        if (bundle == null || !bundle.stamp().equals(version)) {
            throw notFound(id, version, relative);
        }
        final UiBundle.UiFile file = bundle.find(relative);
        if (file == null) {
            throw notFound(id, version, relative);
        }
        final String tag = EntityTags.quote(file.hash());
        final String cache = bundle.development() ? NO_STORE : IMMUTABLE;
        final ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        if (EntityTags.matches(ifNoneMatch, tag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tag).header(HttpHeaders.CACHE_CONTROL, cache)
                    .build();
        }
        response.eTag(tag)
                .header(HttpHeaders.CACHE_CONTROL, cache)
                .header("X-Content-Type-Options", "nosniff")
                .header("Cross-Origin-Resource-Policy", "same-origin")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.size());
        if (!file.script()) {
            response.header("Content-Security-Policy", SANDBOX);
        }
        return response.body(file.resource());
    }

    /**
     * Sends a module's own icon.
     *
     * @param id          the module id
     * @param file        the stamp of the icon followed by {@code .svg}
     * @param ifNoneMatch the entity tags the client holds, or {@code null}
     * @param request     the request, for its raw path
     * @return the icon, or {@code 304 Not Modified}
     */
    @NotNull
    @Operation(summary = "Returns a module's own icon", description = "Returns the SVG icon an active module brings "
            + "in its jar, from the path in the module list's iconUrl. The server checked the icon when it scanned "
            + "the module and refused the module if the icon contained scripts, event handlers, embedded content "
            + "or external references. The file name is the first eight hexadecimal digits of the icon's SHA-256 "
            + "hash, so the response is cached for a year as immutable; any other name is not found. The entity tag "
            + "is the hash in Subresource Integrity form, and a matching If-None-Match gets 304. The response "
            + "carries a sandbox content security policy.")
    @ApiResponse(responseCode = "200", description = "The icon.")
    @ApiResponse(responseCode = "304", description = "The client holds the icon already; no body.")
    @ApiResponse(responseCode = "401", description = "The request is not authenticated.")
    @ApiResponse(responseCode = "404", description = "The module is not active, has no icon of its own, or the "
            + "icon has another stamp.")
    @GetMapping(path = "/modules/{id}/icon/{file}")
    public ResponseEntity<Resource> icon(@Parameter(description = "The module id.", example = "acme.quests")
                                         @NotNull @PathVariable("id") final String id,
                                         @Parameter(description = "The icon's stamp and the extension .svg.",
                                                 example = "5d1c9e07.svg")
                                         @NotNull @PathVariable("file") final String file,
                                         @Parameter(description = "Entity tags the client holds.",
                                                 in = ParameterIn.HEADER)
                                         @Nullable @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false)
                                         final String ifNoneMatch,
                                         @NotNull final HttpServletRequest request) {
        if (refused(request.getRequestURI()) || !ModuleId.isValid(id)) {
            throw iconNotFound(id);
        }
        final InstalledModule module = this.registry.find(ModuleId.of(id)).orElse(null);
        final ModuleIcon icon = module == null || module.state() != InstalledModule.State.ACTIVE ? null
                : module.icon();
        if (icon == null || !file.equals(icon.stamp() + ".svg")) {
            throw iconNotFound(id);
        }
        final String tag = EntityTags.quote(icon.hash());
        if (EntityTags.matches(ifNoneMatch, tag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tag).header(HttpHeaders.CACHE_CONTROL,
                    IMMUTABLE).build();
        }
        return ResponseEntity.ok()
                .eTag(tag)
                .header(HttpHeaders.CACHE_CONTROL, IMMUTABLE)
                .header("X-Content-Type-Options", "nosniff")
                .header("Cross-Origin-Resource-Policy", "same-origin")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .header("Content-Security-Policy", SANDBOX)
                .contentType(MediaType.parseMediaType(ModuleIcon.CONTENT_TYPE))
                .contentLength(icon.size())
                .body(icon.resource());
    }

    /**
     * Returns the refusal of an icon that is not served.
     *
     * @param id the module id as requested
     * @return the {@code 404} exception
     */
    @NotNull
    private static ApiException iconNotFound(@NotNull final String id) {
        return ApiException.notFound("No icon of module " + id + " is served at this path; take the path from the "
                + "iconUrl of GET /api/v1/modules");
    }

    /**
     * Tells whether a raw request path contains a form that a UI file's path never has.
     *
     * @param uri the request URI as the client sent it, still encoded
     * @return {@code true} for an encoded dot, slash, backslash or NUL, a backslash or a NUL
     */
    static boolean refused(@NotNull final String uri) {
        if (uri.indexOf('\\') >= 0 || uri.indexOf('\0') >= 0) {
            return true;
        }
        final String lower = uri.toLowerCase(Locale.ROOT);
        for (final String encoding : REFUSED_ENCODINGS) {
            if (lower.contains(encoding)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the refusal of a file that is not served.
     *
     * @param id      the module id as requested
     * @param version the version as requested
     * @param path    the path as requested
     * @return the {@code 404} exception
     */
    @NotNull
    private static ApiException notFound(@NotNull final String id,
                                         @NotNull final String version,
                                         @NotNull final String path) {
        return ApiException.notFound("No UI file " + path + " of module " + id + " " + version + " is served; load "
                + "the module's UI from the URLs of GET /api/v1/modules");
    }
}
