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

package de.splatgames.parison.server.platform.releases.herald;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.server.platform.releases.crier.CrierModule;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.jetbrains.annotations.NotNull;

/**
 * Packages {@link HeraldModule} and {@link CrierModule} from the test classes into two module jars, the herald with
 * its illustration and both variants of its screenshot.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NewsJars {

    /**
     * The herald's illustration.
     */
    public static final String HERALD = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 160 100\">"
            + "<g data-layer=\"accent\"><rect x=\"20\" y=\"20\" width=\"120\" height=\"60\" fill=\"#000\"/></g></svg>";

    /**
     * Prevents instantiation; the class only holds the function.
     */
    private NewsJars() {
    }

    /**
     * Writes both jars into a directory of their own under {@code target}.
     *
     * @return the directory that holds the jars, for {@code parison.modules.directory}
     * @throws UncheckedIOException if a jar cannot be written
     */
    @NotNull
    public static Path build() {
        final Path directory = Path.of("target", "news-modules");
        try {
            Files.createDirectories(directory);
            write(directory.resolve("herald.jar"), HeraldModule.class, new HeraldModule(), Map.of(
                    "META-INF/parison/illustrations/herald.svg", HERALD.getBytes(StandardCharsets.UTF_8),
                    "META-INF/parison/screenshots/bulk.png", png(1280, 800),
                    "META-INF/parison/screenshots/bulk.dark.png", png(1280, 800),
                    "META-INF/parison/screenshots/bulk-two.png", png(1280, 800),
                    "META-INF/parison/clips/draw.webm", webm(1280, 800, 6000),
                    "META-INF/parison/clips/draw.poster.png", png(1280, 800)));
            write(directory.resolve("crier.jar"), CrierModule.class, new CrierModule(), Map.of());
            return directory;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Returns a still PNG of one gray, as the screenshot files are.
     *
     * @param width  the width in pixels
     * @param height the height in pixels
     * @return the file
     */
    @NotNull
    public static byte[] png(final int width, final int height) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        out.writeBytes(chunk("IHDR", ByteBuffer.allocate(13).putInt(width).putInt(height).put((byte) 8)
                .put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0).array()));
        final byte[] raw = new byte[(width + 1) * height];
        final Deflater deflater = new Deflater(9);
        deflater.setInput(raw);
        deflater.finish();
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        final byte[] buffer = new byte[4096];
        while (!deflater.finished()) {
            data.write(buffer, 0, deflater.deflate(buffer));
        }
        deflater.end();
        out.writeBytes(chunk("IDAT", data.toByteArray()));
        out.writeBytes(chunk("IEND", new byte[0]));
        return out.toByteArray();
    }

    /**
     * Returns a WebM file of one VP9 track with a duration and placeholder frame data, as a clip file is.
     *
     * @param width  the width in pixels
     * @param height the height in pixels
     * @param millis the duration in milliseconds
     * @return the file
     */
    @NotNull
    public static byte[] webm(final int width, final int height, final long millis) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(element(0x1A45DFA3L, join(element(0x4286L, uint(1)), element(0x4282L,
                "webm".getBytes(StandardCharsets.US_ASCII)))));
        out.writeBytes(new byte[] {0x18, 0x53, (byte) 0x80, 0x67, 0x01, -1, -1, -1, -1, -1, -1, -1});
        out.writeBytes(element(0x1549A966L, join(element(0x2AD7B1L, uint(1_000_000)), element(0x4489L,
                ByteBuffer.allocate(8).putDouble((double) millis).array()))));
        out.writeBytes(element(0x1654AE6BL, element(0xAEL, join(element(0xD7L, uint(1)), element(0x83L, uint(1)),
                element(0x86L, "V_VP9".getBytes(StandardCharsets.US_ASCII)), element(0xE0L,
                        join(element(0xB0L, uint(width)), element(0xBAL, uint(height))))))));
        out.writeBytes(new byte[] {0x1F, 0x43, (byte) 0xB6, 0x75, 0x01, -1, -1, -1, -1, -1, -1, -1,
            (byte) 0xE7, (byte) 0x81, 0x00});
        out.writeBytes(new byte[2048]);
        return out.toByteArray();
    }

    /**
     * Returns an EBML element with an eight-byte size.
     *
     * @param id   the element id with its length marker
     * @param data its data
     * @return the element
     */
    @NotNull
    private static byte[] element(final long id, @NotNull final byte[] data) {
        final int idLength = id > 0xFFFFFFL ? 4 : id > 0xFFFFL ? 3 : id > 0xFFL ? 2 : 1;
        final ByteBuffer out = ByteBuffer.allocate(idLength + 8 + data.length);
        for (int index = idLength - 1; index >= 0; index--) {
            out.put((byte) (id >>> (8 * index)));
        }
        out.put((byte) 0x01).put(new byte[] {0, 0, 0}).putInt(data.length).put(data);
        return out.array();
    }

    /**
     * Returns an unsigned integer as four bytes.
     *
     * @param value the value
     * @return the bytes
     */
    @NotNull
    private static byte[] uint(final long value) {
        return ByteBuffer.allocate(4).putInt((int) value).array();
    }

    /**
     * Joins byte arrays.
     *
     * @param parts the arrays
     * @return their bytes one after the other
     */
    @NotNull
    private static byte[] join(@NotNull final byte[]... parts) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (final byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    /**
     * Returns one PNG chunk with its length and checksum.
     *
     * @param type the four-letter type
     * @param data the data
     * @return the chunk
     */
    @NotNull
    private static byte[] chunk(@NotNull final String type, @NotNull final byte[] data) {
        final byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        final CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        return ByteBuffer.allocate(12 + data.length).putInt(data.length).put(typeBytes).put(data)
                .putInt((int) crc.getValue()).array();
    }

    /**
     * Writes one module jar: the classes of the module's package, its manifest and its files.
     *
     * @param jarFile the jar to write
     * @param type    the module class
     * @param module  the module, to build the manifest from
     * @param files   further entries by name
     * @throws IOException if the jar cannot be written
     */
    private static void write(@NotNull final Path jarFile,
                              @NotNull final Class<? extends ParisonModule> type,
                              @NotNull final ParisonModule module,
                              @NotNull final Map<String, byte[]> files) throws IOException {
        final Path classes;
        try {
            classes = Path.of(Objects.requireNonNull(type.getProtectionDomain().getCodeSource()).getLocation()
                    .toURI());
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
        final String packagePath = type.getPackageName().replace('.', '/');
        final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(module), type);
        try (OutputStream file = Files.newOutputStream(jarFile);
             JarOutputStream jar = new JarOutputStream(file);
             Stream<Path> listed = Files.list(classes.resolve(packagePath))) {
            for (final Path classFile : listed.filter(path -> path.toString().endsWith(".class")).sorted().toList()) {
                jar.putNextEntry(new JarEntry(packagePath + "/" + classFile.getFileName()));
                try (InputStream input = Files.newInputStream(classFile)) {
                    input.transferTo(jar);
                }
                jar.closeEntry();
            }
            jar.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
            jar.write(manifest.toJson().getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            for (final Map.Entry<String, byte[]> entry : new TreeMap<>(files).entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
    }
}
