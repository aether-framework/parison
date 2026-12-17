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

package de.splatgames.parison.server.platform.modules.ui;

import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.platform.modules.loading.ModuleScanner;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The shell's manifest {@code parison-shell.json}: the versions of the libraries the shell shares with module UIs and
 * its import map, as the shell build writes it beside {@code index.html}.
 *
 * <p>The server reads it once at start and checks every module UI against its versions: a bundle built for a newer
 * SDK or a newer React minor cannot link against the shell, and a different major of React, Radix UI or Tailwind CSS
 * would break it at run time. The import map's hash is kept for a content security policy.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param formatVersion   the format version of the file, at most {@value #FORMAT_VERSION}
 * @param sdk             the version of {@code @parison/module-sdk} the shell provides
 * @param react           the version of React and React DOM the shell provides
 * @param radix           the version of Radix UI behind {@code @parison/ui}
 * @param tailwindcss     the version of Tailwind CSS that compiled the shell's styles
 * @param imports         the import map: each shared specifier mapped to the URL of its module, sorted
 * @param importMapSha256 the hash of the inline import map's text in Subresource Integrity form
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleScanner
 */
public record ShellManifest(int formatVersion,
                            @NotNull SemanticVersion sdk,
                            @NotNull SemanticVersion react,
                            @NotNull SemanticVersion radix,
                            @NotNull SemanticVersion tailwindcss,
                            @NotNull @Unmodifiable SortedMap<String, String> imports,
                            @NotNull String importMapSha256) {

    /**
     * The highest format version this server reads.
     */
    public static final int FORMAT_VERSION = 1;

    /**
     * The file name of the manifest beside the shell's {@code index.html}.
     */
    public static final String FILE_NAME = "parison-shell.json";

    /**
     * Reads the JSON text.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Validates the components and copies the import map.
     *
     * @throws NullPointerException if a component is {@code null} or the import map contains {@code null}
     * @throws IllegalArgumentException if {@code formatVersion} is not between 1 and {@value #FORMAT_VERSION}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ShellManifest {
        Objects.requireNonNull(sdk, "sdk");
        Objects.requireNonNull(react, "react");
        Objects.requireNonNull(radix, "radix");
        Objects.requireNonNull(tailwindcss, "tailwindcss");
        Objects.requireNonNull(importMapSha256, "importMapSha256");
        if (formatVersion < 1 || formatVersion > FORMAT_VERSION) {
            throw new IllegalArgumentException("The shell manifest has format version " + formatVersion + ", but this "
                    + "server reads format versions 1 to " + FORMAT_VERSION);
        }
        final TreeMap<String, String> sorted = new TreeMap<>();
        for (final Map.Entry<String, String> entry : Objects.requireNonNull(imports, "imports").entrySet()) {
            sorted.put(Objects.requireNonNull(entry.getKey(), "imports key"),
                    Objects.requireNonNull(entry.getValue(), "imports value"));
        }
        imports = Collections.unmodifiableSortedMap(sorted);
    }

    /**
     * Parses the manifest's JSON text.
     *
     * <p>Fields the server does not know are ignored, so a newer shell build can add some.
     *
     * @param json the text of {@code parison-shell.json}
     * @return the manifest
     * @throws NullPointerException if {@code json} is {@code null}
     * @throws IllegalArgumentException if the text is not JSON, a field is missing or has the wrong form, or the
     *                                  format version is not supported; the message names the field
     */
    @NotNull
    public static ShellManifest parse(@NotNull final String json) {
        Objects.requireNonNull(json, "json");
        final JsonNode tree;
        try {
            tree = MAPPER.readTree(json);
        } catch (final JacksonException exception) {
            throw new IllegalArgumentException("The shell manifest is not valid JSON: "
                    + exception.getOriginalMessage(), exception);
        }
        if (tree == null || !tree.isObject()) {
            throw new IllegalArgumentException("The shell manifest is not a JSON object");
        }
        final JsonNode format = tree.get("formatVersion");
        if (format == null || !format.isInt()) {
            throw new IllegalArgumentException("The shell manifest has no integer formatVersion");
        }
        final JsonNode imports = tree.get("imports");
        if (imports == null || !imports.isObject()) {
            throw new IllegalArgumentException("The shell manifest has no imports object");
        }
        final TreeMap<String, String> map = new TreeMap<>();
        for (final Map.Entry<String, JsonNode> entry : imports.properties()) {
            if (!entry.getValue().isString()) {
                throw new IllegalArgumentException("The shell manifest maps " + entry.getKey() + " to a value that "
                        + "is not text");
            }
            map.put(entry.getKey(), entry.getValue().stringValue());
        }
        return new ShellManifest(format.intValue(), version(tree, "sdk"), version(tree, "react"),
                version(tree, "radix"), version(tree, "tailwindcss"), map, text(tree, "importMapSha256"));
    }

    /**
     * Reads a text field.
     *
     * @param tree  the manifest
     * @param field the field name
     * @return the text
     * @throws IllegalArgumentException if the field is missing or not text
     */
    @NotNull
    private static String text(@NotNull final JsonNode tree, @NotNull final String field) {
        final JsonNode value = tree.get(field);
        if (value == null || !value.isString()) {
            throw new IllegalArgumentException("The shell manifest has no text field " + field);
        }
        return value.stringValue();
    }

    /**
     * Reads a version field.
     *
     * @param tree  the manifest
     * @param field the field name
     * @return the version
     * @throws IllegalArgumentException if the field is missing or not a semantic version
     */
    @NotNull
    private static SemanticVersion version(@NotNull final JsonNode tree, @NotNull final String field) {
        final String text = text(tree, field);
        try {
            return SemanticVersion.parse(text);
        } catch (final IllegalArgumentException exception) {
            throw new IllegalArgumentException("The shell manifest's " + field + " \"" + text + "\" is not a "
                    + "semantic version", exception);
        }
    }
}
