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

package de.splatgames.parison.server.platform.modules.dev;

import de.splatgames.parison.server.platform.modules.loading.UiJars;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;

/**
 * Lays out a module project's UI build output for the development mode tests, as the build preset does: the files in
 * {@code target/classes/META-INF/parison/ui/} and the bundle descriptor in {@code target/parison-ui/bundle.json}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DevFolders {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private DevFolders() {
    }

    /**
     * Returns the UI folder of a project.
     *
     * @param project the project directory
     * @return {@code project/target/classes/META-INF/parison/ui}
     */
    @NotNull
    static Path uiFolder(@NotNull final Path project) {
        return project.resolve("target/classes/META-INF/parison/ui");
    }

    /**
     * Writes files into a project's UI folder and a descriptor that lists some of them.
     *
     * @param project the project directory
     * @param files   the files to write, by path
     * @param listed  the paths the descriptor lists
     * @return the UI folder
     * @throws IOException if a file cannot be written
     */
    @NotNull
    static Path write(@NotNull final Path project,
                      @NotNull final Map<String, byte[]> files,
                      @NotNull final List<String> listed) throws IOException {
        final Path folder = uiFolder(project);
        for (final Map.Entry<String, byte[]> file : files.entrySet()) {
            final Path target = folder.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.write(target, file.getValue());
        }
        writeDescriptor(project, listed);
        return folder;
    }

    /**
     * Writes the descriptor of a project, with the standard entry and stylesheet and the fixture's versions.
     *
     * @param project the project directory
     * @param listed  the paths the descriptor lists
     * @throws IOException if the descriptor cannot be written
     */
    static void writeDescriptor(@NotNull final Path project, @NotNull final List<String> listed) throws IOException {
        final List<String> quoted = new ArrayList<>();
        for (final String path : new TreeSet<>(listed)) {
            quoted.add("\"" + path + "\"");
        }
        final Path descriptor = project.resolve("target/parison-ui/bundle.json");
        Files.createDirectories(descriptor.getParent());
        Files.writeString(descriptor, "{\"formatVersion\":1,\"module\":\"core.translation\",\"entry\":\""
                + UiJars.ENTRY + "\",\"styles\":[\"" + UiJars.STYLE + "\"],\"files\":[" + String.join(",", quoted)
                + "],\"sdk\":\"0.1.0\",\"react\":\"19.3.1\",\"radix\":\"1.8.1\",\"tailwindcss\":\"4.3.5\"}",
                StandardCharsets.UTF_8);
    }
}
