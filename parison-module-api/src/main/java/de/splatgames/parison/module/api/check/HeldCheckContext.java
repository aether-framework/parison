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


package de.splatgames.parison.module.api.check;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.service.Services;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;

/**
 * The check context {@link CheckContext#of(String, ProjectDocuments, Services, Extensions, Map, Consumer)} returns:
 * the values it was given, and every report handed to the consumer.
 *
 * <p>The files are held by the {@link ProjectPaths#key(String) keys} of their paths, and every read answers a copy,
 * so neither the test that gave them nor the check that reads them can change what the next read sees.
 *
 * @param project    the project id
 * @param documents  the documents
 * @param services   the services
 * @param extensions the contributions
 * @param files      the files by the keys of their paths, held as given and never handed out
 * @param reported   receives the reported problems
 * @author Erik Pförtner
 * @since 0.1.0
 */
record HeldCheckContext(@NotNull String project,
                        @NotNull ProjectDocuments documents,
                        @NotNull Services services,
                        @NotNull Extensions extensions,
                        @NotNull Map<String, byte[]> files,
                        @NotNull Consumer<Problem> reported) implements CheckContext {

    /**
     * Checks the components.
     *
     * @param project    the project id
     * @param documents  the documents
     * @param services   the services
     * @param extensions the contributions
     * @param files      the files by the keys of their paths
     * @param reported   receives the reported problems
     * @throws NullPointerException if an argument is {@code null}
     */
    HeldCheckContext {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(documents, "documents");
        Objects.requireNonNull(services, "services");
        Objects.requireNonNull(extensions, "extensions");
        files = Map.copyOf(files);
        Objects.requireNonNull(reported, "reported");
    }

    /**
     * Hands a problem to the consumer.
     *
     * @param problem the problem
     * @throws NullPointerException if {@code problem} is {@code null}
     */
    @Override
    public void report(@NotNull final Problem problem) {
        this.reported.accept(Objects.requireNonNull(problem, "problem"));
    }

    /**
     * Reads a file the context was given.
     *
     * @param path the project path
     * @return a copy of the file, or empty if the path names none of the files
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Override
    public Optional<byte[]> file(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return ProjectPaths.resolve("", path).map(ProjectPaths::key).map(this.files::get).map(byte[]::clone);
    }

    /**
     * Keys the files a test gives by their paths, copying each.
     *
     * @param files the files by their project paths
     * @return the copies by the keys of the paths
     * @throws NullPointerException     if the map, a path or a file is {@code null}
     * @throws IllegalArgumentException if a path names nothing in the project, or two paths name the same file
     */
    @NotNull
    static Map<String, byte[]> files(@NotNull final Map<String, byte[]> files) {
        final Map<String, byte[]> keyed = new HashMap<>();
        Objects.requireNonNull(files, "files").forEach((path, bytes) -> {
            final String key = ProjectPaths.key(ProjectPaths.resolve("", Objects.requireNonNull(path, "path"))
                    .orElseThrow(() -> new IllegalArgumentException("The path " + path + " names no file")));
            if (keyed.put(key, Objects.requireNonNull(bytes, "file").clone()) != null) {
                throw new IllegalArgumentException("Two paths name the file " + path);
            }
        });
        return Map.copyOf(keyed);
    }
}
