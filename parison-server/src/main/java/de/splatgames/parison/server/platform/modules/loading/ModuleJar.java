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

package de.splatgames.parison.server.platform.modules.loading;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.media.Clip;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.template.FolderTemplate;
import de.splatgames.parison.module.api.template.FolderTemplateCheck;
import de.splatgames.parison.module.api.template.TemplateProblem;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads what the server needs from a module jar before loading any of its code: the manifest, the shared packages it
 * would bring along, the files of its browser UI, its icon, and the jar's hash.
 *
 * <h2>Malformed and tampered jars</h2>
 * A jar is a zip file, and a zip file can name the same entry twice; the JDK then reads one copy and lists both, so
 * the server would check one file and another tool could unpack the other. {@link #readManifest(Path)}, which the
 * scanner runs first, therefore refuses any jar with a duplicate entry name. A signed jar is verified while its
 * entries are read: an entry whose digest does not match the signature makes the JDK throw a
 * {@link SecurityException}, which every method here reports as an {@link IllegalArgumentException} that names the
 * mismatch, so a tampered jar fails like any other unreadable module instead of escaping the scan.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleJar {

    /**
     * The jar entry of the manifest.
     */
    static final String MANIFEST_ENTRY = ModuleManifest.RESOURCE;

    /**
     * The largest manifest the server reads, in bytes; a manifest is a few hundred bytes.
     */
    static final int MAX_MANIFEST_BYTES = 1 << 20;

    /**
     * The largest license text that is shown, far above any known license file.
     */
    static final int MAX_LEGAL_TEXT_BYTES = 2 << 20;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ModuleJar() {
    }

    /**
     * Reads the manifest of a module jar.
     *
     * @param jar the jar file
     * @return the manifest
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if the jar names an entry twice, has no manifest, a manifest above
     *                                  {@value #MAX_MANIFEST_BYTES} bytes, an invalid one, or a signature that does
     *                                  not match the manifest; the message names the problem
     */
    @NotNull
    static ModuleManifest readManifest(@NotNull final Path jar) throws IOException {
        Objects.requireNonNull(jar, "jar");
        try (JarFile file = new JarFile(jar.toFile())) {
            requireUniqueEntries(file);
            final JarEntry entry = file.getJarEntry(MANIFEST_ENTRY);
            if (entry == null) {
                throw new IllegalArgumentException("The jar has no " + MANIFEST_ENTRY + "; build the module with "
                        + "the Parison manifest generator");
            }
            try (InputStream input = file.getInputStream(entry)) {
                final byte[] bytes = input.readNBytes(MAX_MANIFEST_BYTES + 1);
                if (bytes.length > MAX_MANIFEST_BYTES) {
                    throw new IllegalArgumentException("The manifest is larger than " + MAX_MANIFEST_BYTES + " bytes");
                }
                return ModuleManifest.parse(new String(bytes, StandardCharsets.UTF_8));
            }
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
    }

    /**
     * Lists the shared packages a module jar contains classes of.
     *
     * @param jar the jar file
     * @return the shared package prefixes in alphabetical order, so the report does not depend on the order of the
     *         jar's entries; empty for a well-built module
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if the jar's signature cannot be checked
     */
    @NotNull
    static Set<String> bundledSharedPackages(@NotNull final Path jar) throws IOException {
        Objects.requireNonNull(jar, "jar");
        final Set<String> found = new TreeSet<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            final Enumeration<JarEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                final String prefix = SharedPackages.sharedPrefixOf(entries.nextElement().getName());
                if (prefix != null) {
                    found.add(prefix);
                }
            }
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
        return found;
    }

    /**
     * Lists the packages a module jar contains classes of.
     *
     * <p>The scanner compares them with the API packages other modules declare: a jar that bundles another module's
     * API instead of depending on it with {@code provided} scope would see its own copy of the API types, and its
     * contributions would not fit that module's extension points.
     *
     * @param jar the jar file
     * @return the package names in alphabetical order, the unnamed package as the empty text
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if the jar's signature cannot be checked
     */
    @NotNull
    static Set<String> classPackages(@NotNull final Path jar) throws IOException {
        Objects.requireNonNull(jar, "jar");
        final Set<String> found = new TreeSet<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            final Enumeration<JarEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                final String name = entries.nextElement().getName();
                if (name.endsWith(".class") && !name.startsWith("META-INF/")) {
                    final int slash = name.lastIndexOf('/');
                    found.add(slash < 0 ? "" : name.substring(0, slash).replace('/', '.'));
                }
            }
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
        return found;
    }

    /**
     * Reads the files of the module's browser UI, every file below {@value ModuleManifest#UI_DIRECTORY}.
     *
     * <p>The files are read into memory once, at scan time; the jar does not change while the server runs. Directory
     * entries are skipped.
     *
     * @param jar the jar file
     * @return the files by their path relative to the UI directory, sorted; empty if the jar has none
     * @throws NullPointerException if {@code jar} is {@code null}
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if a path is invalid per {@link ModuleManifest.Ui#isValidPath(String)}, a path
     *                                  occurs twice, a limit of {@link UiBundle} is exceeded, or a file does not match
     *                                  the jar's signature; the message names the file or the mismatch
     */
    @NotNull
    static SortedMap<String, byte[]> readUi(@NotNull final Path jar) throws IOException {
        Objects.requireNonNull(jar, "jar");
        final SortedMap<String, byte[]> files = new TreeMap<>();
        long total = 0;
        try (JarFile file = new JarFile(jar.toFile())) {
            final Enumeration<JarEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                final JarEntry entry = entries.nextElement();
                final String name = entry.getName();
                if (!name.startsWith(ModuleManifest.UI_DIRECTORY) || entry.isDirectory()) {
                    continue;
                }
                final String path = name.substring(ModuleManifest.UI_DIRECTORY.length());
                if (!ModuleManifest.Ui.isValidPath(path)) {
                    throw new IllegalArgumentException("The UI file \"" + path + "\" has an invalid path; UI paths "
                            + "consist of segments of A-Z, a-z, 0-9, '.', '_' and '-' separated by '/'");
                }
                if (files.containsKey(path)) {
                    throw new IllegalArgumentException("The jar contains the UI file " + path + " twice");
                }
                if (files.size() == UiBundle.MAX_FILES) {
                    throw new IllegalArgumentException("The module's UI has more than " + UiBundle.MAX_FILES
                            + " files");
                }
                final byte[] bytes;
                try (InputStream input = file.getInputStream(entry)) {
                    bytes = input.readNBytes(UiBundle.MAX_FILE_BYTES + 1);
                }
                if (bytes.length > UiBundle.MAX_FILE_BYTES) {
                    throw new IllegalArgumentException("The UI file " + path + " is larger than "
                            + UiBundle.MAX_FILE_BYTES + " bytes");
                }
                total += bytes.length;
                if (total > UiBundle.MAX_TOTAL_BYTES) {
                    throw new IllegalArgumentException("The module's UI files are larger than "
                            + UiBundle.MAX_TOTAL_BYTES + " bytes together");
                }
                files.put(path, bytes);
            }
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
        return files;
    }

    /**
     * Reads and checks the module's own icon at {@value ModuleIcon#ENTRY}.
     *
     * @param jar the jar file
     * @return the checked icon, or {@code null} if the jar has none
     * @throws NullPointerException if {@code jar} is {@code null}
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if the icon is refused by {@link ModuleIcon#check(byte[])}, or does not match
     *                                  the jar's signature; the message names the problem
     */
    @Nullable
    static ModuleIcon readIcon(@NotNull final Path jar) throws IOException {
        Objects.requireNonNull(jar, "jar");
        try (JarFile file = new JarFile(jar.toFile())) {
            final JarEntry entry = file.getJarEntry(ModuleIcon.ENTRY);
            if (entry == null || entry.isDirectory()) {
                return null;
            }
            final byte[] bytes;
            try (InputStream input = file.getInputStream(entry)) {
                bytes = input.readNBytes(ModuleIcon.MAX_BYTES + 1);
            }
            return ModuleIcon.check(bytes);
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
    }

    /**
     * Reads and checks the illustrations a module declares, each against its file in the jar.
     *
     * @param jar        the jar file
     * @param definition the module's checked declaration
     * @return the checked illustrations by name, in declaration order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if a file is missing or refused by
     *                                  {@link Illustration#check(IllustrationDefinition, byte[])}, or does not match
     *                                  the jar's signature; the message lists every problem
     */
    @NotNull
    static Map<String, Illustration> readIllustrations(@NotNull final Path jar,
                                                       @NotNull final ModuleDefinition definition)
            throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(definition, "definition");
        final Map<String, Illustration> illustrations = new LinkedHashMap<>();
        if (definition.illustrations().isEmpty()) {
            return illustrations;
        }
        final List<String> problems = new ArrayList<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            for (final IllustrationDefinition illustration : definition.illustrations()) {
                final JarEntry entry = file.getJarEntry(illustration.entry());
                if (entry == null || entry.isDirectory()) {
                    problems.add("The illustration " + illustration.name() + " has no file " + illustration.entry()
                            + " in the jar");
                    continue;
                }
                final byte[] bytes;
                try (InputStream input = file.getInputStream(entry)) {
                    bytes = input.readNBytes(Illustration.MAX_BYTES + 1);
                }
                try {
                    illustrations.put(illustration.name(), Illustration.check(illustration, bytes));
                } catch (final IllegalArgumentException exception) {
                    problems.add(exception.getMessage());
                }
            }
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", problems));
        }
        return illustrations;
    }

    /**
     * Reads and checks the screenshots a module declares, each variant against its file in the jar.
     *
     * <p>A screenshot whose files fail the check is left out and its problem returned, so the module loads without
     * it; see {@link Screenshot#checkFiles(java.util.Collection, java.util.function.Function)}.
     *
     * @param jar        the jar file
     * @param definition the module's checked declaration
     * @return the checked files by screenshot name, and the problems
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if a file does not match the jar's signature
     */
    @NotNull
    static Screenshot.Files readScreenshots(@NotNull final Path jar, @NotNull final ModuleDefinition definition)
            throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(definition, "definition");
        if (definition.screenshots().isEmpty()) {
            return new Screenshot.Files(Map.of(), List.of());
        }
        try (JarFile file = new JarFile(jar.toFile())) {
            return Screenshot.checkFiles(definition.screenshots(), name -> {
                final JarEntry entry = file.getJarEntry(name);
                if (entry == null || entry.isDirectory()) {
                    return null;
                }
                try (InputStream input = file.getInputStream(entry)) {
                    return input.readNBytes(Screenshot.MAX_BYTES + 1);
                } catch (final IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (final UncheckedIOException exception) {
            throw exception.getCause();
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
    }

    /**
     * Reads and checks the clips a module declares, each variant against its files in the jar.
     *
     * <p>A clip whose files fail the check is left out and its problem returned, so the module loads without it; see
     * {@link Clip#checkFiles(java.util.Collection, java.util.function.Function)}.
     *
     * @param jar        the module jar
     * @param definition the module's checked definition
     * @return the checked files by clip name, and the problems
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if a file does not match the jar's signature
     */
    @NotNull
    static Clip.Files readClips(@NotNull final Path jar, @NotNull final ModuleDefinition definition)
            throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(definition, "definition");
        if (definition.releaseNotes().clips().isEmpty()) {
            return new Clip.Files(Map.of(), List.of());
        }
        try (JarFile file = new JarFile(jar.toFile())) {
            return Clip.checkFiles(definition.releaseNotes().clips(), name -> {
                final JarEntry entry = file.getJarEntry(name);
                if (entry == null || entry.isDirectory()) {
                    return null;
                }
                try (InputStream input = file.getInputStream(entry)) {
                    return input.readNBytes(Clip.MAX_BYTES + 1);
                } catch (final IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (final UncheckedIOException exception) {
            throw exception.getCause();
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
    }

    /**
     * Reads and checks the folder templates a module declares, each against its file in the jar.
     *
     * <p>A template whose file is missing or has problems is kept with its problems, so an administrator sees why it
     * is not offered; the module loads either way. A missing file is reported as a problem of kind
     * {@link TemplateProblem.Kind#EMPTY} that names the file.
     *
     * @param jar        the jar file
     * @param definition the module's checked declaration
     * @return the checks by template name, in declaration order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if a file does not match the jar's signature
     */
    @NotNull
    static Map<String, FolderTemplateCheck> readFolderTemplates(@NotNull final Path jar,
                                                                @NotNull final ModuleDefinition definition)
            throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(definition, "definition");
        final Map<String, FolderTemplateCheck> templates = new LinkedHashMap<>();
        if (definition.folderTemplates().isEmpty()) {
            return templates;
        }
        try (JarFile file = new JarFile(jar.toFile())) {
            for (final String name : definition.folderTemplates()) {
                final String entryName = FolderTemplate.entry(name);
                final JarEntry entry = file.getJarEntry(entryName);
                if (entry == null || entry.isDirectory()) {
                    templates.put(name, new FolderTemplateCheck(null, List.of(new TemplateProblem(1, 1, "",
                            TemplateProblem.Kind.EMPTY, Map.of("file", entryName), "The jar has no file " + entryName
                            + "; rebuild the module with the template in src/main/resources/" + entryName, ""))));
                    continue;
                }
                try (InputStream input = file.getInputStream(entry)) {
                    templates.put(name, FolderTemplate.read(input.readNBytes(FolderTemplate.MAX_BYTES + 1)));
                }
            }
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
        return templates;
    }

    /**
     * Names every folder template that has problems, for the module's warnings.
     *
     * @param templates the checks by template name
     * @return one warning per template with problems, naming the first problem and how many there are
     */
    @NotNull
    static List<String> templateWarnings(@NotNull final Map<String, FolderTemplateCheck> templates) {
        final List<String> warnings = new ArrayList<>();
        templates.forEach((name, check) -> {
            if (!check.ok()) {
                final TemplateProblem first = check.problems().getFirst();
                final int more = check.problems().size() - 1;
                warnings.add("The folder template " + name + " is not offered: line " + first.line() + ", column "
                        + first.column() + ": " + first.message() + (more == 0 ? "" : " (and " + more + " more)"));
            }
        });
        return warnings;
    }

    /**
     * Tells whether a jar has any file below {@value ModuleManifest#UI_DIRECTORY}, without reading the files.
     *
     * @param jar the jar file
     * @return {@code true} if the jar has at least one UI file
     * @throws NullPointerException if {@code jar} is {@code null}
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if the jar's signature cannot be checked
     */
    static boolean containsUi(@NotNull final Path jar) throws IOException {
        Objects.requireNonNull(jar, "jar");
        try (JarFile file = new JarFile(jar.toFile())) {
            final Enumeration<JarEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                final JarEntry entry = entries.nextElement();
                if (entry.getName().startsWith(ModuleManifest.UI_DIRECTORY) && !entry.isDirectory()) {
                    return true;
                }
            }
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
        return false;
    }

    /**
     * Refuses a jar that names an entry more than once.
     *
     * <p>The JDK finds one copy of a duplicated name while other zip readers may take the other, so the content the
     * server checks would not be the content that ends up elsewhere.
     *
     * @param file the open jar
     * @throws IllegalArgumentException if an entry name occurs twice; the message names it
     */
    private static void requireUniqueEntries(@NotNull final JarFile file) {
        final Set<String> names = new HashSet<>();
        final Enumeration<JarEntry> entries = file.entries();
        while (entries.hasMoreElements()) {
            final String name = entries.nextElement().getName();
            if (!names.add(name)) {
                throw new IllegalArgumentException("The jar contains the entry " + name + " more than once; rebuild "
                        + "the module");
            }
        }
    }

    /**
     * Reads one license text of a module jar.
     *
     * <p>The file is read as UTF-8, with or without a byte order mark; a file that is not valid UTF-8 is read as
     * ISO-8859-1, which older license files use for names. Lines are separated by a line feed.
     *
     * @param jar      the jar file
     * @param resource the entry the module declares the text in
     * @return the text, or empty if the jar has no such file or it is larger than {@value #MAX_LEGAL_TEXT_BYTES}
     *         bytes
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if the jar cannot be read
     * @throws IllegalArgumentException if the file does not match the jar's signature
     */
    @NotNull
    static Optional<String> readLegalText(@NotNull final Path jar, @NotNull final String resource)
            throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(resource, "resource");
        final byte[] bytes;
        try (JarFile file = new JarFile(jar.toFile())) {
            final JarEntry entry = file.getJarEntry(resource);
            if (entry == null || entry.isDirectory()) {
                return Optional.empty();
            }
            try (InputStream input = file.getInputStream(entry)) {
                bytes = input.readNBytes(MAX_LEGAL_TEXT_BYTES + 1);
            }
        } catch (final SecurityException exception) {
            throw signatureMismatch(exception);
        }
        if (bytes.length > MAX_LEGAL_TEXT_BYTES) {
            return Optional.empty();
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (final CharacterCodingException exception) {
            text = new String(bytes, StandardCharsets.ISO_8859_1);
        }
        return Optional.of((text.startsWith("\uFEFF") ? text.substring(1) : text).replace("\r\n", "\n"));
    }

    /**
     * Describes a signed jar whose content does not match its signature.
     *
     * @param exception the JDK's verification failure
     * @return the exception to throw, with the JDK's failure as its cause
     */
    @NotNull
    private static IllegalArgumentException signatureMismatch(@NotNull final SecurityException exception) {
        return new IllegalArgumentException("The jar's signature does not match its content (" + exception.getMessage()
                + "); the jar was changed after it was signed, so install the module's original jar", exception);
    }

    /**
     * Computes the SHA-256 hash of a jar file, so an administrator can tell which build of a module is installed.
     *
     * @param jar the jar file
     * @return the hash in lower-case hexadecimal, as {@code sha256sum} prints it
     * @throws NullPointerException if {@code jar} is {@code null}
     * @throws IOException if the file cannot be read
     */
    @NotNull
    static String sha256(@NotNull final Path jar) throws IOException {
        Objects.requireNonNull(jar, "jar");
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The Java runtime offers no SHA-256", exception);
        }
        try (InputStream input = Files.newInputStream(jar)) {
            final byte[] buffer = new byte[1 << 16];
            int read = input.read(buffer);
            while (read >= 0) {
                digest.update(buffer, 0, read);
                read = input.read(buffer);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
