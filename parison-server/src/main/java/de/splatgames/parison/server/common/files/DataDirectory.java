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

package de.splatgames.parison.server.common.files;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The directory the server keeps its files in: the stored file contents and the temporary files of uploads, archive
 * imports and exports.
 *
 * <p>The directory is {@value #PROPERTY}, by default {@value #DEFAULT} below the working directory, the same
 * directory the default H2 database and the secret key file live in. A relative path is resolved against the working
 * directory once, at start, so the server never depends on a later change of it. The directory is created if it is
 * missing.
 *
 * <p>The component is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemporaryFiles
 */
@Component
public class DataDirectory {

    /**
     * The setting that names the directory.
     */
    public static final String PROPERTY = "parison.data-directory";

    /**
     * The directory without the setting, relative to the working directory.
     */
    public static final String DEFAULT = "data";

    /**
     * The directory, absolute and normalized.
     */
    @NotNull
    private final Path path;

    /**
     * Resolves and creates the directory.
     *
     * @param directory the directory from {@value #PROPERTY}
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws UncheckedIOException if the directory cannot be created
     */
    public DataDirectory(@NotNull @Value("${" + PROPERTY + ":" + DEFAULT + "}") final String directory) {
        Objects.requireNonNull(directory, "directory");
        this.path = Path.of(directory).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.path);
        } catch (final IOException exception) {
            throw new UncheckedIOException("The data directory " + this.path + " cannot be created; set "
                    + PROPERTY + " to a directory the server may write to", exception);
        }
    }

    /**
     * Returns the directory.
     *
     * @return the absolute, normalized path
     */
    @NotNull
    public Path path() {
        return this.path;
    }

    /**
     * Returns a directory below the data directory, created if it is missing.
     *
     * @param name the name of the directory, a single path segment
     * @return the absolute path
     * @throws NullPointerException     if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is not a single, plain segment
     * @throws UncheckedIOException     if the directory cannot be created
     */
    @NotNull
    public Path directory(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.indexOf('/') >= 0
                || name.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("The directory name \"" + name + "\" is not a single segment");
        }
        final Path directory = this.path.resolve(name);
        try {
            Files.createDirectories(directory);
        } catch (final IOException exception) {
            throw new UncheckedIOException("The directory " + directory + " cannot be created", exception);
        }
        return directory;
    }

    /**
     * Describes the directory.
     *
     * @return the path
     */
    @NotNull
    @Override
    public String toString() {
        return "DataDirectory[" + this.path + "]";
    }
}
