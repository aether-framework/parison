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

package de.splatgames.parison.server.platform.legal.module.bard;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.jetbrains.annotations.NotNull;

/**
 * Packages {@link BardModule} into a module jar with its license texts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BardJar {

    /**
     * The entry of the module's own license text.
     */
    static final String LICENSE = "META-INF/LICENSE";

    /**
     * The entry of the Lute library's license text, in UTF-8.
     */
    static final String LUTE = "META-INF/legal/lute.txt";

    /**
     * The entry of the Harp library's license text, in ISO-8859-1.
     */
    static final String HARP = "META-INF/legal/harp.txt";

    /**
     * The module's own license text.
     */
    public static final String LICENSE_TEXT = "MIT License\n\n  Copyright © 2026 Acme\n\nPermission is granted.\n";

    /**
     * The Lute library's license text.
     */
    public static final String LUTE_TEXT = "BSD 3-Clause\n\nCopyright © 2020 Łucja\n";

    /**
     * The Harp library's license text.
     */
    public static final String HARP_TEXT = "MIT License\n\nCopyright © 2011 Jürgen\n";

    /**
     * Prevents instantiation; the class only holds the function.
     */
    private BardJar() {
    }

    /**
     * Writes the jar into a directory of its own under {@code target}. It also holds a file the module does not
     * declare as a legal text, {@code META-INF/secret.txt}.
     *
     * @return the directory that holds the jar, for {@code parison.modules.directory}
     * @throws UncheckedIOException if the jar cannot be written
     */
    @NotNull
    public static Path build() {
        final Path directory = Path.of("target", "bard-modules");
        final String type = BardModule.class.getName().replace('.', '/') + ".class";
        try {
            Files.createDirectories(directory);
            try (OutputStream file = Files.newOutputStream(directory.resolve("bard.jar"));
                 JarOutputStream jar = new JarOutputStream(file);
                 InputStream input = BardModule.class.getClassLoader().getResourceAsStream(type)) {
                write(jar, type, Objects.requireNonNull(input, type).readAllBytes());
                write(jar, ModuleManifest.RESOURCE, ModuleManifest.of(ModuleDefinition.of(new BardModule()),
                        BardModule.class).toJson().getBytes(StandardCharsets.UTF_8));
                write(jar, LICENSE, ("\uFEFF" + LICENSE_TEXT.replace("\n", "\r\n")).getBytes(StandardCharsets.UTF_8));
                write(jar, LUTE, LUTE_TEXT.getBytes(StandardCharsets.UTF_8));
                write(jar, HARP, HARP_TEXT.getBytes(StandardCharsets.ISO_8859_1));
                write(jar, "META-INF/secret.txt", "not a license".getBytes(StandardCharsets.UTF_8));
            }
            return directory;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Writes one entry.
     *
     * @param jar   the jar
     * @param name  the entry's name
     * @param bytes its content
     * @throws IOException if the entry cannot be written
     */
    private static void write(@NotNull final JarOutputStream jar,
                              @NotNull final String name,
                              @NotNull final byte[] bytes) throws IOException {
        jar.putNextEntry(new JarEntry(name));
        jar.write(bytes);
        jar.closeEntry();
    }
}
