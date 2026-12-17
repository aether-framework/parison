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

import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.platform.modules.loading.ModuleScanner;
import de.splatgames.parison.server.platform.modules.web.v1.ModuleAssetController;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

/**
 * The browser UI of a module, held in memory: every file of the bundle by its exact path, with its content type and
 * entity tag, ready to be served.
 *
 * <p>A bundle is built once from the files of a module jar, or from a development folder each time it is rebuilt, and
 * never changes afterwards. Requests find a file only by its exact path in {@link #find(String)}, so no path a client
 * sends can reach anything outside the bundle. The class loader is deliberately not involved: it would fall through
 * to other modules and to the server for a file the bundle lacks.
 *
 * <h2>Checks</h2>
 * {@link #check} decides whether a set of files may be served for a module and collects every reason against it:
 * <ul>
 *   <li>The files are exactly the manifest's {@code ui.files}, each with the hash listed there.</li>
 *   <li>Every file has an extension of the {@linkplain #contentTypeOf(String) content-type table}.</li>
 *   <li>No script contains a copy of React. A script that carries {@value #REACT_ELEMENT} and <em>defines</em>
 *       {@value #REACT_INTERNALS}, as {@code name:} or {@code name =} rather than reading it, is React 19's own code.
 *       A script with both {@value #LEGACY_REACT_ELEMENT} and {@value #LEGACY_REACT_INTERNALS} is React 18 or older.
 *       A script that only carries {@value #REACT_ELEMENT}, or reads the internals without defining them, is a
 *       warning: {@code react-is} contains the symbol's name, and libraries built on React read its internals.</li>
 *   <li>The SDK is not newer than the host's. The React version is not newer than the shell's at minor level, and the
 *       majors of React, Radix UI and Tailwind CSS equal the shell's. A different Tailwind CSS minor is a warning.</li>
 * </ul>
 * The limits of {@link #MAX_FILES}, {@link #MAX_FILE_BYTES} and {@link #MAX_TOTAL_BYTES} are enforced while the files
 * are read.
 *
 * <h2>Stamps</h2>
 * The path segment after the module id in every URL of a bundle is its stamp. A jar's files are cached by browsers
 * for a year as immutable, so the stamp of a jar's bundle, {@link #jarStamp}, changes with every change of any file:
 * it is the module version followed by a fingerprint of the manifest's {@code ui.files}, the paths with their hashes.
 * A module rebuilt with changed files under the same version, or with files whose names carry no content hash, still
 * gets new URLs. A development folder gets {@code dev-<millis>} per rebuild and is never cached.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleScanner
 * @see ModuleAssetController
 */
public final class UiBundle {

    /**
     * The most files a bundle may have.
     */
    public static final int MAX_FILES = 2_048;

    /**
     * The largest file a bundle may have, in bytes: 8 MiB.
     */
    public static final int MAX_FILE_BYTES = 8 << 20;

    /**
     * The most bytes all files of a bundle may have together: 32 MiB.
     */
    public static final long MAX_TOTAL_BYTES = 32L << 20;

    /**
     * The text every React build carries in its element symbol; {@code react-is} carries it too.
     */
    static final String REACT_ELEMENT = "react.transitional.element";

    /**
     * The name of the internals object only React itself defines.
     */
    static final String REACT_INTERNALS = "__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE";

    /**
     * The text React 18 and older carry in their element symbol.
     */
    static final String LEGACY_REACT_ELEMENT = "react.element";

    /**
     * The name of the internals object of React 18 and older.
     */
    static final String LEGACY_REACT_INTERNALS = "__SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED";

    /**
     * How many hexadecimal digits of the files' fingerprint a jar's stamp carries.
     */
    private static final int FINGERPRINT_DIGITS = 8;

    /**
     * The content type of every extension a bundle may contain.
     */
    private static final Map<String, String> CONTENT_TYPES = Map.ofEntries(
            Map.entry("js", "text/javascript;charset=utf-8"),
            Map.entry("mjs", "text/javascript;charset=utf-8"),
            Map.entry("css", "text/css;charset=utf-8"),
            Map.entry("json", "application/json"),
            Map.entry("map", "application/json"),
            Map.entry("svg", "image/svg+xml"),
            Map.entry("png", "image/png"),
            Map.entry("webp", "image/webp"),
            Map.entry("avif", "image/avif"),
            Map.entry("woff2", "font/woff2"),
            Map.entry("wasm", "application/wasm"));

    /**
     * The module the bundle belongs to.
     */
    @NotNull
    private final ModuleId module;

    /**
     * The path segment after the module id in every URL of the bundle.
     */
    @NotNull
    private final String stamp;

    /**
     * The manifest's description of the bundle.
     */
    @NotNull
    private final ModuleManifest.Ui ui;

    /**
     * Every file by its exact path.
     */
    @NotNull
    private final SortedMap<String, UiFile> files;

    /**
     * Whether the bundle is served from a development folder.
     */
    private final boolean development;

    /**
     * Creates a bundle from checked files.
     *
     * @param module      the module
     * @param stamp       the path segment after the module id
     * @param ui          the manifest's description of the bundle
     * @param files       every file by its exact path
     * @param development whether the bundle comes from a development folder
     */
    private UiBundle(@NotNull final ModuleId module,
                     @NotNull final String stamp,
                     @NotNull final ModuleManifest.Ui ui,
                     @NotNull final SortedMap<String, UiFile> files,
                     final boolean development) {
        this.module = module;
        this.stamp = stamp;
        this.ui = ui;
        this.files = Collections.unmodifiableSortedMap(new TreeMap<>(files));
        this.development = development;
    }

    /**
     * Checks the files of a module's UI and builds the bundle if nothing speaks against it.
     *
     * @param module      the module id, for the URLs
     * @param ui          the manifest's description of the bundle
     * @param present     the files found, by their path relative to the UI directory
     * @param shell       the shell's manifest, or {@code null} if the server has none; the checks against the shell's
     *                    versions are then skipped with a warning
     * @param stamp       the path segment after the module id in the bundle's URLs: {@link #jarStamp} for a jar,
     *                    {@code dev-<millis>} for a development folder
     * @param development whether the files come from a development folder
     * @return the bundle with its warnings, or every problem found
     * @throws NullPointerException if an argument other than {@code shell} is {@code null}
     */
    @NotNull
    public static Checked check(@NotNull final ModuleId module,
                                @NotNull final ModuleManifest.Ui ui,
                                @NotNull final Map<String, byte[]> present,
                                @Nullable final ShellManifest shell,
                                @NotNull final String stamp,
                                final boolean development) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(ui, "ui");
        Objects.requireNonNull(present, "present");
        Objects.requireNonNull(stamp, "stamp");
        final List<String> problems = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        checkFiles(ui, present, problems);
        final SortedMap<String, UiFile> files = new TreeMap<>();
        for (final Map.Entry<String, byte[]> entry : new TreeMap<>(present).entrySet()) {
            final String path = entry.getKey();
            final String type = contentTypeOf(path);
            if (type == null) {
                problems.add("The UI file " + path + " has a type the server does not serve; allowed are .js, .mjs, "
                        + ".css, .json, .map, .svg, .png, .webp, .avif, .woff2 and .wasm");
                continue;
            }
            if (isScript(path)) {
                scanForReact(path, entry.getValue(), problems, warnings);
            }
            files.put(path, new UiFile(entry.getValue(), type, ModuleManifest.Ui.hashOf(entry.getValue())));
        }
        checkVersions(ui, shell, problems, warnings);
        if (!problems.isEmpty()) {
            return new Checked(null, problems, warnings);
        }
        return new Checked(new UiBundle(module, stamp, ui, files, development), List.of(), warnings);
    }

    /**
     * Returns the stamp of a jar's bundle: the module version, a hyphen, and the first {@value #FINGERPRINT_DIGITS}
     * hexadecimal digits of the SHA-256 hash over the manifest's file list.
     *
     * <p>The hash covers each listed path and its hash, in path order, as UTF-8 lines {@code <path>\n<hash>\n}, so
     * it changes when any file's content, name or presence changes, and it does not depend on the jar's entry order.
     *
     * @param version the module version
     * @param ui      the manifest's UI section
     * @return for example {@code 0.1.0-3f2a1b9c}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String jarStamp(@NotNull final SemanticVersion version, @NotNull final ModuleManifest.Ui ui) {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(ui, "ui");
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The Java runtime offers no SHA-256", exception);
        }
        for (final Map.Entry<String, String> file : new TreeMap<>(ui.files()).entrySet()) {
            digest.update((file.getKey() + "\n" + file.getValue() + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return version + "-" + HexFormat.of().formatHex(digest.digest()).substring(0, FINGERPRINT_DIGITS);
    }

    /**
     * Returns the content type the server sends for a file.
     *
     * @param path the file's path
     * @return the content type, or {@code null} if the extension is not in the table and the file cannot be served
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    static String contentTypeOf(@NotNull final String path) {
        final String name = path.substring(path.lastIndexOf('/') + 1);
        final int dot = name.lastIndexOf('.');
        return dot < 0 ? null : CONTENT_TYPES.get(name.substring(dot + 1));
    }

    /**
     * Tells whether a file is a script, which the browser runs rather than only displays.
     *
     * @param path the file's path
     * @return {@code true} for {@code .js} and {@code .mjs} files
     */
    static boolean isScript(@NotNull final String path) {
        return path.endsWith(".js") || path.endsWith(".mjs");
    }

    /**
     * Returns the module the bundle belongs to.
     *
     * @return the module id
     */
    @NotNull
    public ModuleId module() {
        return this.module;
    }

    /**
     * Returns the path segment after the module id in every URL of the bundle.
     *
     * @return the version and files' fingerprint for a jar, see {@link #jarStamp}; {@code dev-<millis>} for a
     *         development folder
     */
    @NotNull
    public String stamp() {
        return this.stamp;
    }

    /**
     * Returns the manifest's description of the bundle.
     *
     * @return the UI section
     */
    @NotNull
    public ModuleManifest.Ui ui() {
        return this.ui;
    }

    /**
     * Tells whether the bundle is served from a development folder.
     *
     * @return {@code true} in development mode
     */
    public boolean development() {
        return this.development;
    }

    /**
     * Returns the files by their exact paths.
     *
     * @return the files, sorted by path
     */
    @NotNull
    @Unmodifiable
    public SortedMap<String, UiFile> files() {
        return this.files;
    }

    /**
     * Finds a file by its exact path.
     *
     * @param path the path relative to the UI directory, without a leading slash
     * @return the file, or {@code null} if the bundle has no file at exactly that path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public UiFile find(@NotNull final String path) {
        return this.files.get(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns the absolute URL path of a file of the bundle.
     *
     * @param path the file's path relative to the UI directory
     * @return for example {@code /modules/acme.quests/0.1.0-5d1c9e07/entry-3f2a1b9c.js}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public String url(@NotNull final String path) {
        return "/modules/" + this.module.value() + "/" + this.stamp + "/" + Objects.requireNonNull(path, "path");
    }

    /**
     * Describes the bundle for the module list.
     *
     * @return the entry and stylesheet URLs, the SDK version, the development flag and the document data versions
     */
    @NotNull
    public ModuleInfo.Ui info() {
        return new ModuleInfo.Ui(this.url(this.ui.entry()), this.ui.styles().stream().map(this::url).toList(),
                this.ui.sdk().toString(), this.development, this.ui.documents());
    }

    /**
     * Describes the bundle for logs.
     *
     * @return for example {@code UiBundle[acme.quests 0.1.0-5d1c9e07, 3 files]}
     */
    @NotNull
    @Override
    public String toString() {
        return "UiBundle[" + this.module + " " + this.stamp + ", " + this.files.size() + " files]";
    }

    /**
     * Compares the files found with the ones the manifest lists.
     *
     * @param ui       the manifest's description
     * @param present  the files found
     * @param problems receives the mismatch
     */
    private static void checkFiles(@NotNull final ModuleManifest.Ui ui,
                                   @NotNull final Map<String, byte[]> present,
                                   @NotNull final List<String> problems) {
        final List<String> mismatches = new ArrayList<>();
        for (final String path : new TreeSet<>(present.keySet())) {
            final String expected = ui.files().get(path);
            if (expected == null) {
                mismatches.add("stale file " + path);
            } else if (!expected.equals(ModuleManifest.Ui.hashOf(present.get(path)))) {
                mismatches.add("changed file " + path);
            }
        }
        for (final String path : ui.files().keySet()) {
            if (!present.containsKey(path)) {
                mismatches.add("missing file " + path);
            }
        }
        if (!mismatches.isEmpty()) {
            problems.add("The module's UI files do not match its manifest (" + String.join(", ", mismatches)
                    + "); rebuild the module");
        }
    }

    /**
     * Looks for a copy of React in a script.
     *
     * @param path     the script's path
     * @param content  the script's bytes
     * @param problems receives a bundled React
     * @param warnings receives a script with React's element symbol only
     */
    private static void scanForReact(@NotNull final String path,
                                     @NotNull final byte[] content,
                                     @NotNull final List<String> problems,
                                     @NotNull final List<String> warnings) {
        final boolean element = indexOf(content, REACT_ELEMENT, 0) >= 0;
        final boolean modern = element && defines(content, REACT_INTERNALS);
        final boolean legacy = indexOf(content, LEGACY_REACT_ELEMENT, 0) >= 0
                && indexOf(content, LEGACY_REACT_INTERNALS, 0) >= 0;
        if (modern || legacy) {
            problems.add("The UI file " + path + " contains its own copy of React; mark react and react-dom as "
                    + "external, which the Parison build preset does, so the module uses the shell's React");
        } else if (element) {
            warnings.add("The UI file " + path + " contains " + REACT_ELEMENT + ", as react-is does; if the module "
                    + "bundles React, the shell refuses to load it");
        }
    }

    /**
     * Tells whether a script defines a property of a name rather than only reading it.
     *
     * <p>A definition is the name, optionally closed by a quote, followed by optional white space and then
     * {@code :} (an object literal) or a single {@code =} (an assignment). {@code ==}, {@code ===} and {@code =>} are
     * no definitions, and neither is a name followed by anything else, such as a reader's {@code ;}, {@code ,},
     * {@code .} or {@code )}.
     *
     * @param content the script's bytes
     * @param name    the ASCII property name
     * @return {@code true} if some occurrence of the name is defined
     */
    private static boolean defines(@NotNull final byte[] content, @NotNull final String name) {
        int start = indexOf(content, name, 0);
        while (start >= 0) {
            int next = start + name.length();
            if (next < content.length && (content[next] == '"' || content[next] == '\'' || content[next] == '`')) {
                next++;
            }
            while (next < content.length && (content[next] == ' ' || content[next] == '\t' || content[next] == '\n'
                    || content[next] == '\r')) {
                next++;
            }
            if (next < content.length) {
                final byte operator = content[next];
                final byte following = next + 1 < content.length ? content[next + 1] : 0;
                if (operator == ':' || (operator == '=' && following != '=' && following != '>')) {
                    return true;
                }
            }
            start = indexOf(content, name, start + 1);
        }
        return false;
    }

    /**
     * Checks the versions the bundle was built for against the host and the shell.
     *
     * @param ui       the manifest's description
     * @param shell    the shell's manifest, or {@code null}
     * @param problems receives versions the shell cannot run
     * @param warnings receives versions that may differ in details, and the skipped checks
     */
    private static void checkVersions(@NotNull final ModuleManifest.Ui ui,
                                      @Nullable final ShellManifest shell,
                                      @NotNull final List<String> problems,
                                      @NotNull final List<String> warnings) {
        final SemanticVersion host = shell == null ? ModuleApi.compatibilityVersion()
                : ModuleApi.withoutSnapshot(shell.sdk());
        if (ModuleApi.withoutSnapshot(ui.sdk()).compareTo(host) > 0) {
            problems.add("The module's UI was built with the SDK " + ui.sdk() + ", which is newer than this server's "
                    + host + "; install a newer Parison or build the module with this SDK");
        }
        if (shell == null) {
            warnings.add("The server has no shell manifest (" + ShellManifest.FILE_NAME + "), so the React, Radix "
                    + "UI and Tailwind CSS versions of the module's UI were not checked");
            return;
        }
        if (ui.react().major() != shell.react().major()) {
            problems.add(majorMismatch("React", ui.react(), shell.react()));
        } else if (ui.react().minor() > shell.react().minor()) {
            problems.add("The module's UI was built for React " + ui.react() + ", which is newer than the shell's "
                    + shell.react() + "; build it against React " + shell.react().major() + "."
                    + shell.react().minor() + " or install a newer Parison");
        }
        if (ui.radix().major() != shell.radix().major()) {
            problems.add(majorMismatch("Radix UI", ui.radix(), shell.radix()));
        }
        if (ui.tailwindcss().major() != shell.tailwindcss().major()) {
            problems.add(majorMismatch("Tailwind CSS", ui.tailwindcss(), shell.tailwindcss()));
        } else if (ui.tailwindcss().minor() != shell.tailwindcss().minor()) {
            warnings.add("The module's styles were compiled with Tailwind CSS " + ui.tailwindcss() + ", the shell's "
                    + "with " + shell.tailwindcss() + "; utilities may differ in details until the module is rebuilt");
        }
    }

    /**
     * Describes a major version the shell cannot run.
     *
     * @param library the library's name
     * @param module  the version the module was built for
     * @param shell   the version the shell provides
     * @return the problem
     */
    @NotNull
    private static String majorMismatch(@NotNull final String library,
                                        @NotNull final SemanticVersion module,
                                        @NotNull final SemanticVersion shell) {
        return "The module's UI was built for " + library + " " + module + ", but the shell provides " + shell
                + "; build the module for " + library + " " + shell.major() + " or install a matching Parison";
    }

    /**
     * Finds an ASCII text in bytes.
     *
     * @param content the bytes
     * @param text    the ASCII text
     * @param from    the index to start searching at
     * @return the index of the first occurrence at or after {@code from}, or {@code -1} if there is none
     */
    private static int indexOf(@NotNull final byte[] content, @NotNull final String text, final int from) {
        final byte[] needle = text.getBytes(StandardCharsets.US_ASCII);
        final int last = content.length - needle.length;
        for (int start = from; start <= last; start++) {
            if (content[start] != needle[0]) {
                continue;
            }
            int index = 1;
            while (index < needle.length && content[start + index] == needle[index]) {
                index++;
            }
            if (index == needle.length) {
                return start;
            }
        }
        return -1;
    }

    /**
     * The outcome of {@link #check}: a bundle and its warnings, or the problems that stop it.
     *
     * @param bundle   the bundle, or {@code null} if there are problems
     * @param problems why the files cannot be served; empty if {@code bundle} is present
     * @param warnings what may go wrong even though the bundle can be served
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Checked(@Nullable UiBundle bundle,
                          @NotNull @Unmodifiable List<String> problems,
                          @NotNull @Unmodifiable List<String> warnings) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a list is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Checked {
            problems = List.copyOf(problems);
            warnings = List.copyOf(warnings);
        }
    }

    /**
     * One file of a bundle: its bytes, its content type and its entity tag.
     *
     * <p>Instances are immutable and thread-safe; the bytes are never handed out for writing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class UiFile {

        /**
         * The file's bytes, never changed after construction.
         */
        @NotNull
        private final byte[] content;

        /**
         * The content type the server sends.
         */
        @NotNull
        private final String contentType;

        /**
         * The file's hash in Subresource Integrity form.
         */
        @NotNull
        private final String hash;

        /**
         * Creates a file.
         *
         * @param content     the bytes, which the file takes over without copying
         * @param contentType the content type
         * @param hash        the hash in Subresource Integrity form
         */
        UiFile(@NotNull final byte[] content, @NotNull final String contentType, @NotNull final String hash) {
            this.content = Objects.requireNonNull(content, "content");
            this.contentType = Objects.requireNonNull(contentType, "contentType");
            this.hash = Objects.requireNonNull(hash, "hash");
        }

        /**
         * Returns the content type the server sends.
         *
         * @return for example {@code text/javascript;charset=utf-8}
         */
        @NotNull
        public String contentType() {
            return this.contentType;
        }

        /**
         * Returns the file's hash, which is also its entity tag without the quotes.
         *
         * @return {@code sha256-} followed by the Base64 encoding of the SHA-256 hash
         */
        @NotNull
        public String hash() {
            return this.hash;
        }

        /**
         * Returns the file's size.
         *
         * @return the number of bytes
         */
        public int size() {
            return this.content.length;
        }

        /**
         * Returns the file as a resource to send; reading it never changes the file.
         *
         * @return a resource over the file's bytes
         */
        @NotNull
        public Resource resource() {
            return new ByteArrayResource(this.content);
        }

        /**
         * Tells whether the file is a script.
         *
         * @return {@code true} for a {@code .js} or {@code .mjs} file
         */
        public boolean script() {
            return this.contentType.startsWith("text/javascript");
        }
    }
}
