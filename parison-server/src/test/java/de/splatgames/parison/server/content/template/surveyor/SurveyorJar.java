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

package de.splatgames.parison.server.content.template.surveyor;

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
 * Builds the jar of {@link SurveyorModule} with its template files, for the template tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SurveyorJar {

    /**
     * The template that passes: regions with their maps, named in three languages.
     */
    public static final String BY_REGION = """
            name: By region
            description: A folder per region
            translations:
              de: { name: Nach Regionen, description: Ein Ordner pro Region }
            folders:
              - name: Regions
                translations: { de: Regionen }
                folders:
                  - name: Harbor
                    translations: { de: Hafen }
                    modules: [acme.surveyor, core.translation]
                  - name: Forest
                    translations: { de: Wald }
              - name: Shared
                translations: { de: Gemeinsam }
            """;

    /**
     * The template with a problem on line 3.
     */
    public static final String BROKEN = """
            name: Broken
            folders:
              - name: 2024
            """;

    /**
     * Prevents instantiation.
     */
    private SurveyorJar() {
    }

    /**
     * Builds the jar into a directory.
     *
     * @param directory the directory, created if missing
     * @return the directory that holds the jar, for {@code parison.modules.directory}
     */
    @NotNull
    public static Path build(@NotNull final Path directory) {
        try {
            Files.createDirectories(directory);
            final Path classes = Path.of(Objects.requireNonNull(SurveyorModule.class.getProtectionDomain()
                    .getCodeSource()).getLocation().toURI());
            final String packagePath = SurveyorModule.class.getPackageName().replace('.', '/');
            final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(new SurveyorModule()),
                    SurveyorModule.class);
            try (OutputStream file = Files.newOutputStream(directory.resolve("surveyor.jar"));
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
                jar.putNextEntry(new JarEntry("META-INF/parison/folder-templates/by-region.yaml"));
                jar.write(BY_REGION.getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
                jar.putNextEntry(new JarEntry("META-INF/parison/folder-templates/broken.yaml"));
                jar.write(BROKEN.getBytes(StandardCharsets.UTF_8));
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
