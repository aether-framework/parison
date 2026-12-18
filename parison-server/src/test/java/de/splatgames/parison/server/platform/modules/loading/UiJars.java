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

import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.CertPath;
import java.security.cert.CertificateFactory;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipFile;
import jdk.security.jarsigner.JarSigner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Builds Translation module jars with a browser UI for the tests: the real module's classes with a manifest whose
 * {@code ui} section and UI files the test chooses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class UiJars {

    /**
     * The Translation module jar the build copies for the tests.
     */
    public static final Path TRANSLATION = Path.of(System.getProperty("parison.test.modules"))
            .resolve("parison-module-translation.jar");

    /**
     * The entry module of the standard bundle.
     */
    public static final String ENTRY = "entry-1a2b3c4d.js";

    /**
     * The stylesheet of the standard bundle.
     */
    public static final String STYLE = "style-5e6f7a8b.css";

    /**
     * A lazily loaded chunk of the standard bundle.
     */
    public static final String CHUNK = "chunks/Table-9c0d1e2f.js";

    /**
     * An image of the standard bundle.
     */
    public static final String ICON = "icon.svg";

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private UiJars() {
    }

    /**
     * Returns the files of a small, valid bundle.
     *
     * @return the files by path, in a fixed order
     */
    @NotNull
    public static Map<String, byte[]> standardFiles() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(ENTRY, bytes("""
                import { jsx } from "react/jsx-runtime";
                export default { id: "core.translation" };
                """));
        files.put(STYLE, bytes(".parison-translation-grid { display: grid; }\n"));
        files.put(CHUNK, bytes("export const Table = () => null;\n"));
        files.put(ICON, bytes("<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>\n"));
        return files;
    }

    /**
     * Returns the UI section for files, built for the shell versions of the test fixture.
     *
     * @param files the files the section lists, with their hashes
     * @return the section
     */
    @NotNull
    public static ModuleManifest.Ui ui(@NotNull final Map<String, byte[]> files) {
        return ui(files, "0.1.0", "19.3.1", "1.8.1", "4.3.5");
    }

    /**
     * Returns the UI section for files and versions.
     *
     * @param files       the files the section lists, with their hashes
     * @param sdk         the SDK version
     * @param react       the React version
     * @param radix       the Radix UI version
     * @param tailwindcss the Tailwind CSS version
     * @return the section, with the standard entry and stylesheet and the Translation module's data versions
     */
    @NotNull
    public static ModuleManifest.Ui ui(@NotNull final Map<String, byte[]> files,
                                       @NotNull final String sdk,
                                       @NotNull final String react,
                                       @NotNull final String radix,
                                       @NotNull final String tailwindcss) {
        final TreeMap<String, String> hashes = new TreeMap<>();
        for (final Map.Entry<String, byte[]> file : files.entrySet()) {
            hashes.put(file.getKey(), ModuleManifest.Ui.hashOf(file.getValue()));
        }
        return new ModuleManifest.Ui(ENTRY, List.of(STYLE), hashes, SemanticVersion.parse(sdk),
                SemanticVersion.parse(react), SemanticVersion.parse(radix), SemanticVersion.parse(tailwindcss),
                new TreeMap<>(Map.of("table", 5)));
    }

    /**
     * Writes a copy of the Translation module jar with a UI section and UI files.
     *
     * @param target the jar to write
     * @param ui     the manifest's UI section, or {@code null} for none
     * @param files  the files to put below the UI directory, by path
     * @throws IOException if a jar cannot be read or written
     */
    public static void write(@NotNull final Path target,
                             @Nullable final ModuleManifest.Ui ui,
                             @NotNull final Map<String, byte[]> files) throws IOException {
        write(target, ui, files, List.of());
    }

    /**
     * Writes a copy of the Translation module jar with a UI section, UI files and further raw entries, which may
     * repeat a name the jar already has.
     *
     * <p>{@link JarOutputStream} refuses a duplicate name, so each repeated name is first written under a placeholder
     * of the same length, whose last character is a control character, and the placeholder bytes are then replaced
     * by the real name in the local header and the central directory. A name is not covered by the entry's CRC, so
     * the result is a well-formed zip file with two entries of the same name, as other zip writers can produce it.
     *
     * @param target the jar to write
     * @param ui     the manifest's UI section, or {@code null} for none
     * @param files  the files to put below the UI directory, by path
     * @param raw    further entries by their full name, written last and in order
     * @throws IOException if a jar cannot be read or written
     */
    public static void write(@NotNull final Path target,
                             @Nullable final ModuleManifest.Ui ui,
                             @NotNull final Map<String, byte[]> files,
                             @NotNull final List<Map.Entry<String, byte[]>> raw) throws IOException {
        final ModuleManifest manifest = ModuleJar.readManifest(TRANSLATION).withUi(Optional.ofNullable(ui));
        final Set<String> written = new HashSet<>();
        final Map<String, String> placeholders = new LinkedHashMap<>();
        try (JarFile input = new JarFile(TRANSLATION.toFile());
             OutputStream file = Files.newOutputStream(target);
             JarOutputStream output = new JarOutputStream(file)) {
            final Enumeration<JarEntry> entries = input.entries();
            while (entries.hasMoreElements()) {
                final JarEntry entry = entries.nextElement();
                if (entry.getName().equals(ModuleManifest.RESOURCE)
                        || entry.getName().startsWith(ModuleManifest.UI_DIRECTORY)) {
                    continue;
                }
                written.add(entry.getName());
                output.putNextEntry(new JarEntry(entry.getName()));
                try (InputStream content = input.getInputStream(entry)) {
                    content.transferTo(output);
                }
                output.closeEntry();
            }
            written.add(ModuleManifest.RESOURCE);
            output.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
            output.write(bytes(manifest.toJson()));
            output.closeEntry();
            for (final Map.Entry<String, byte[]> entry : files.entrySet()) {
                written.add(ModuleManifest.UI_DIRECTORY + entry.getKey());
                output.putNextEntry(new JarEntry(ModuleManifest.UI_DIRECTORY + entry.getKey()));
                output.write(entry.getValue());
                output.closeEntry();
            }
            for (final Map.Entry<String, byte[]> entry : raw) {
                final String name = written.add(entry.getKey()) ? entry.getKey()
                        : placeholder(entry.getKey(), placeholders);
                output.putNextEntry(new JarEntry(name));
                output.write(entry.getValue());
                output.closeEntry();
            }
        }
        if (!placeholders.isEmpty()) {
            final byte[] content = Files.readAllBytes(target);
            for (final Map.Entry<String, String> placeholder : placeholders.entrySet()) {
                replaceAll(content, bytes(placeholder.getKey()), bytes(placeholder.getValue()));
            }
            Files.write(target, content);
        }
    }

    /**
     * Returns a new placeholder for a repeated entry name and remembers it.
     *
     * @param name         the repeated name
     * @param placeholders the placeholders so far, mapped to their names; receives the new one
     * @return the name with its last character replaced by a control character no earlier placeholder uses
     */
    @NotNull
    private static String placeholder(@NotNull final String name, @NotNull final Map<String, String> placeholders) {
        final String placeholder = name.substring(0, name.length() - 1) + (char) (1 + placeholders.size());
        placeholders.put(placeholder, name);
        return placeholder;
    }

    /**
     * Signs a jar with a new, self-signed key, as {@code jarsigner} does.
     *
     * @param source the jar to sign
     * @param target the signed jar to write
     * @param work   a directory for the key store
     * @throws IOException if a file cannot be read or written, or {@code keytool} fails
     */
    public static void sign(@NotNull final Path source, @NotNull final Path target, @NotNull final Path work)
            throws IOException {
        final Path store = work.resolve("signer.p12");
        final char[] password = "changeit".toCharArray();
        final Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool")
                .toString(), "-genkeypair", "-keystore", store.toString(), "-storetype", "PKCS12", "-storepass",
                "changeit", "-keypass", "changeit", "-alias", "module", "-keyalg", "EC", "-dname", "CN=Parison test",
                "-validity", "2").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (!keytool.waitFor(Patience.seconds(60), TimeUnit.SECONDS)) {
                keytool.destroyForcibly();
                throw new IOException("keytool did not finish within 60 seconds");
            }
        } catch (final InterruptedException exception) {
            keytool.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for keytool", exception);
        }
        if (keytool.exitValue() != 0) {
            throw new IOException("keytool failed with exit code " + keytool.exitValue());
        }
        try (InputStream input = Files.newInputStream(store);
             ZipFile zip = new ZipFile(source.toFile());
             OutputStream output = Files.newOutputStream(target)) {
            final KeyStore keys = KeyStore.getInstance("PKCS12");
            keys.load(input, password);
            final PrivateKey key = (PrivateKey) keys.getKey("module", password);
            final CertPath chain = CertificateFactory.getInstance("X.509").generateCertPath(
                    Arrays.asList(keys.getCertificateChain("module")));
            new JarSigner.Builder(key, chain).build().sign(zip, output);
        } catch (final GeneralSecurityException exception) {
            throw new IOException("Signing " + source + " failed", exception);
        }
    }

    /**
     * Copies a jar entry by entry without verifying it, replacing the content of one entry and keeping everything
     * else, the signature files included.
     *
     * @param source      the jar to copy
     * @param target      the jar to write
     * @param name        the entry to replace
     * @param replacement the entry's new content
     * @throws IOException if a jar cannot be read or written
     */
    public static void replaceEntry(@NotNull final Path source,
                                    @NotNull final Path target,
                                    @NotNull final String name,
                                    @NotNull final byte[] replacement) throws IOException {
        try (JarFile input = new JarFile(source.toFile(), false);
             OutputStream file = Files.newOutputStream(target);
             JarOutputStream output = new JarOutputStream(file)) {
            final Enumeration<JarEntry> entries = input.entries();
            while (entries.hasMoreElements()) {
                final JarEntry entry = entries.nextElement();
                output.putNextEntry(new JarEntry(entry.getName()));
                if (entry.getName().equals(name)) {
                    output.write(replacement);
                } else {
                    try (InputStream content = input.getInputStream(entry)) {
                        content.transferTo(output);
                    }
                }
                output.closeEntry();
            }
        }
    }

    /**
     * Replaces every occurrence of a byte sequence by another of the same length.
     *
     * @param content     the bytes, changed in place
     * @param search      the sequence to find
     * @param replacement the sequence to put in its place
     */
    private static void replaceAll(@NotNull final byte[] content,
                                   @NotNull final byte[] search,
                                   @NotNull final byte[] replacement) {
        for (int start = 0; start <= content.length - search.length; start++) {
            if (Arrays.equals(content, start, start + search.length, search, 0, search.length)) {
                System.arraycopy(replacement, 0, content, start, replacement.length);
            }
        }
    }

    /**
     * Returns the UTF-8 bytes of a text.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    public static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
