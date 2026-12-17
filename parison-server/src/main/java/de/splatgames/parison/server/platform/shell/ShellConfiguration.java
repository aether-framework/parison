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

package de.splatgames.parison.server.platform.shell;

import java.io.IOException;
import java.time.Duration;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serves the files of the shell and answers the paths of its client-side routes with its {@code index.html}.
 *
 * <p>A request first looks for a file of that name in the shell. If there is none and the path looks like a route of
 * the shell, the shell's entry page is served instead and the shell shows the right screen itself. Paths of the API,
 * the OpenAPI document and Swagger UI, and paths whose last segment has a file extension (other than a module id in
 * {@code whats-new/<owner>}, the changelog of one owner), never fall back: a missing
 * endpoint or asset stays a {@code 404}. Controllers are matched before this handler, so it never hides an endpoint.
 * The paths below {@code /modules/} are reserved for the files of module UIs, and the paths below {@code /dev/} for
 * the development endpoints such as the stream of rebuilt module UIs; neither falls back, so an authenticated request
 * for a missing path there is a {@code 404} like an anonymous one is a {@code 401}, never the shell's entry page.
 * The paths below {@code /.well-known/} are the documents clients discover a server by: those Parison serves answer
 * before this handler, and any other, such as {@code openid-configuration} a client probes after the authorization
 * server's metadata, is a {@code 404}, never a page of HTML a client would try to read as JSON.
 *
 * <h2>Caching</h2>
 * The shell sets its cache headers itself, so Spring Security's default {@code no-cache, no-store} never applies to
 * its files:
 * <ul>
 *   <li>{@code /assets/**}: {@code public, max-age=31536000, immutable}. The build puts a content hash into the name
 *       of every file there, so a changed file has a new URL.</li>
 *   <li>Everything else, above all {@code index.html} and {@code parison-shell.json}: {@code no-cache}. The browser
 *       keeps a copy but asks before every use, so a new shell build is picked up at the next load.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class ShellConfiguration implements WebMvcConfigurer {

    /**
     * The class path folder the build places the shell in.
     */
    private static final String LOCATION = "classpath:/static/";

    /**
     * The class path folder of the shell's content-hashed files.
     */
    private static final String ASSETS = "classpath:/static/assets/";

    /**
     * How long a browser may keep a content-hashed file.
     */
    private static final Duration ONE_YEAR = Duration.ofDays(365);

    /**
     * The changelog of one owner, {@code whats-new/<owner>}: its last segment is a module id, whose dots are no file
     * extension.
     */
    private static final Pattern WHATS_NEW_OF_OWNER = Pattern.compile("whats-new/[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*)+");

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public ShellConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Registers the shell's content-hashed files as immutable, and its other files for every path, with the fallback
     * to the entry page, as {@code no-cache}.
     *
     * @param registry the registry of resource handlers
     */
    @Override
    public void addResourceHandlers(@NotNull final ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**")
                .addResourceLocations(ASSETS)
                .setCacheControl(CacheControl.maxAge(ONE_YEAR).cachePublic().immutable())
                .resourceChain(true)
                .addResolver(new PathResourceResolver());
        registry.addResourceHandler("/**")
                .addResourceLocations(LOCATION)
                .setCacheControl(CacheControl.noCache())
                .resourceChain(true)
                .addResolver(new ShellResolver());
    }

    /**
     * Tells whether a path that matches no file is a route of the shell.
     *
     * @param path the request path without its leading slash, for example {@code projects/42/members}
     * @return {@code true} if the entry page should answer the path
     */
    static boolean isShellRoute(@NotNull final String path) {
        if (path.startsWith("api/") || path.equals("api") || path.startsWith("v3/") || path.startsWith("swagger-ui")
                || path.startsWith("modules/") || path.equals("modules") || path.startsWith("dev/")
                || path.equals("dev") || path.startsWith(".well-known/") || path.equals(".well-known")) {
            return false;
        }
        // The changelog of one owner is addressed by its id, and module ids are qualified (acme.tilemap).
        if (WHATS_NEW_OF_OWNER.matcher(path).matches()) {
            return true;
        }
        final String lastSegment = path.substring(path.lastIndexOf('/') + 1);
        return lastSegment.indexOf('.') < 0;
    }

    /**
     * Resolves a request to a file of the shell, or to the entry page for a route of the shell.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ShellResolver extends PathResourceResolver {

        /**
         * Creates the resolver.
         */
        ShellResolver() {
        }

        /**
         * Returns the file of that path, the entry page for a route of the shell, or nothing.
         *
         * @param resourcePath the request path relative to the shell's folder
         * @param location     the shell's folder
         * @return the resource to send, or {@code null} for a {@code 404}
         * @throws IOException if the class path cannot be read
         */
        @Nullable
        @Override
        protected Resource getResource(@NotNull final String resourcePath, @NotNull final Resource location)
                throws IOException {
            final Resource file = super.getResource(resourcePath, location);
            if (file != null) {
                return file;
            }
            if (!isShellRoute(resourcePath)) {
                return null;
            }
            final Resource entry = new ClassPathResource("static/index.html");
            return entry.exists() ? entry : null;
        }
    }
}
