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

package de.splatgames.parison.server.common.security;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

/**
 * The Content-Security-Policy of the shell: scripts only from this server, plus the inline scripts of the shell's
 * own {@code index.html} by their hash, no plugins, no base address and no framing.
 *
 * <p>The shell's {@code index.html} carries one inline script, the import map that ties modules to the shell's
 * shared libraries. Its content changes with every build, so the policy reads the page once when the server starts
 * and allows exactly the inline scripts it finds there, by their SHA-256 hash. Any other inline script, an injected
 * one above all, does not run. Styles may be inline, since the interface sets them on elements; fetches, images,
 * fonts and workers stay on this server (images and workers also from {@code data:} and {@code blob:} addresses the
 * page made itself).
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShellPolicy {

    /**
     * Where the build places the shell's page.
     */
    public static final String INDEX = "static/index.html";

    /**
     * An inline script: a script element without a {@code src} attribute, and its content.
     */
    private static final Pattern INLINE_SCRIPT = Pattern.compile("<script(?![^>]*\\bsrc\\s*=)[^>]*>(.*?)</script>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    /**
     * Not instantiable.
     */
    private ShellPolicy() {
        throw new AssertionError("No instances");
    }

    /**
     * Builds the policy for the shell on the class path.
     *
     * @return the header value
     * @throws UncheckedIOException if the page exists but cannot be read
     */
    @NotNull
    public static String forClassPath() {
        final Resource index = new ClassPathResource(INDEX);
        if (!index.exists()) {
            return of("");
        }
        try (InputStream in = index.getInputStream()) {
            return of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (final IOException exception) {
            throw new UncheckedIOException("The shell's page cannot be read", exception);
        }
    }

    /**
     * Builds the policy for a page.
     *
     * @param page the page's HTML
     * @return the header value
     */
    @NotNull
    public static String of(@NotNull final String page) {
        final StringBuilder scripts = new StringBuilder("'self'");
        for (final String hash : inlineHashes(page)) {
            scripts.append(" '").append(hash).append('\'');
        }
        return "default-src 'self'; script-src " + scripts + "; style-src 'self' 'unsafe-inline'; "
                + "img-src 'self' data: blob:; font-src 'self' data:; connect-src 'self'; worker-src 'self' blob:; "
                + "object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'";
    }

    /**
     * Returns the hashes of a page's inline scripts in the form a policy names them.
     *
     * @param page the page's HTML
     * @return the hashes, such as {@code sha256-...}
     */
    @NotNull
    @Unmodifiable
    static List<String> inlineHashes(@NotNull final String page) {
        final List<String> hashes = new ArrayList<>();
        final Matcher matcher = INLINE_SCRIPT.matcher(page);
        while (matcher.find()) {
            try {
                hashes.add("sha256-" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256")
                        .digest(matcher.group(1).getBytes(StandardCharsets.UTF_8))));
            } catch (final NoSuchAlgorithmException exception) {
                throw new IllegalStateException("SHA-256 is part of every Java runtime", exception);
            }
        }
        return List.copyOf(hashes);
    }
}
