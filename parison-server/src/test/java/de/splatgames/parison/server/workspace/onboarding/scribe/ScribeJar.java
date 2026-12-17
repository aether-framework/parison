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

package de.splatgames.parison.server.workspace.onboarding.scribe;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;

/**
 * Packages {@link ScribeModule} from the test classes into a module jar, with its illustration files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScribeJar {

    /**
     * The scene of writing: a pen and a line that appears.
     */
    public static final String WRITE_LINES = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 160 100\">"
            + "<g data-layer=\"wash\"><rect width=\"160\" height=\"100\" rx=\"8\" fill=\"#000\" opacity=\"0.3\"/></g>"
            + "<g data-layer=\"ink\" data-scene=\"pen\"><path d=\"M100 20l20 20-40 40H60V60z\" fill=\"#000\"/></g>"
            + "<g data-layer=\"accent\" data-scene=\"line\"><rect x=\"20\" y=\"80\" width=\"90\" height=\"4\" "
            + "fill=\"#000\"/></g></svg>";

    /**
     * The cover: three lines.
     */
    public static final String COVER = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 160 100\">"
            + "<title>Scribe</title><g data-layer=\"accent\"><path d=\"M20 30h120M20 50h100M20 70h80\" "
            + "stroke=\"#000\" stroke-width=\"4\"/></g></svg>";

    /**
     * Prevents instantiation; the class only holds the function.
     */
    private ScribeJar() {
    }

    /**
     * Writes the jar with the regular illustrations into a directory of its own under {@code target}.
     *
     * @return the directory that holds the jar, for {@code parison.modules.directory}
     * @throws UncheckedIOException if the jar cannot be written
     */
    @NotNull
    public static Path build() {
        return build(Path.of("target", "scribe-modules"), WRITE_LINES);
    }

    /**
     * Writes the jar into a directory, with a given scene file.
     *
     * @param directory  the directory to write {@code scribe.jar} into
     * @param writeLines the content of the scene file
     * @return the directory
     * @throws UncheckedIOException if the jar cannot be written
     */
    @NotNull
    public static Path build(@NotNull final Path directory, @NotNull final String writeLines) {
        try {
            Files.createDirectories(directory);
            final Path classes = Path.of(Objects.requireNonNull(ScribeModule.class.getProtectionDomain()
                    .getCodeSource()).getLocation().toURI());
            final String packagePath = ScribeModule.class.getPackageName().replace('.', '/');
            final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(new ScribeModule()),
                    ScribeModule.class);
            try (OutputStream file = Files.newOutputStream(directory.resolve("scribe.jar"));
                 JarOutputStream jar = new JarOutputStream(file);
                 Stream<Path> files = Files.list(classes.resolve(packagePath))) {
                for (final Path classFile : files.filter(path -> path.toString().endsWith(".class")).sorted()
                        .toList()) {
                    jar.putNextEntry(new JarEntry(packagePath + "/" + classFile.getFileName()));
                    try (InputStream input = Files.newInputStream(classFile)) {
                        input.transferTo(jar);
                    }
                    jar.closeEntry();
                }
                jar.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
                jar.write(manifest.toJson().getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
                jar.putNextEntry(new JarEntry("META-INF/parison/illustrations/write-lines.svg"));
                jar.write(writeLines.getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
                jar.putNextEntry(new JarEntry("META-INF/parison/illustrations/scribe.svg"));
                jar.write(COVER.getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
            }
            return directory;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
