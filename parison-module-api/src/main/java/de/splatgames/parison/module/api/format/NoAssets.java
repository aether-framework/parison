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

package de.splatgames.parison.module.api.format;

import de.splatgames.parison.module.api.reference.AssetRef;
import java.io.InputStream;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The files of {@link FormatAssets#none()}: there are none, so every question answers empty.
 *
 * <p>The instance is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum NoAssets implements FormatAssets {

    /**
     * The one instance.
     */
    INSTANCE;

    /**
     * Answers that the file is not there.
     *
     * @param file the file
     * @return empty
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Override
    public Optional<String> relativePath(@NotNull final AssetRef file) {
        Objects.requireNonNull(file, "file");
        return Optional.empty();
    }

    /**
     * Answers that the file is not there.
     *
     * @param file the file
     * @param from the path of the file the path is written into
     * @return empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<String> relativePath(@NotNull final AssetRef file, @NotNull final String from) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(from, "from");
        return Optional.empty();
    }

    /**
     * Answers that the file is not there.
     *
     * @param file the file
     * @return empty
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Override
    public Optional<AssetInfo> info(@NotNull final AssetRef file) {
        Objects.requireNonNull(file, "file");
        return Optional.empty();
    }

    /**
     * Answers that the file is not there.
     *
     * @param file the file
     * @return empty
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Override
    public Optional<InputStream> open(@NotNull final AssetRef file) {
        Objects.requireNonNull(file, "file");
        return Optional.empty();
    }

    /**
     * Answers that no file lies there.
     *
     * @param relative the path
     * @return empty
     * @throws NullPointerException if {@code relative} is {@code null}
     */
    @NotNull
    @Override
    public Optional<AssetRef> byPath(@NotNull final String relative) {
        Objects.requireNonNull(relative, "relative");
        return Optional.empty();
    }

    /**
     * Answers that no file lies there.
     *
     * @param relative the path
     * @param from     the path of the file that writes it
     * @return empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<AssetRef> byPath(@NotNull final String relative, @NotNull final String from) {
        Objects.requireNonNull(relative, "relative");
        Objects.requireNonNull(from, "from");
        return Optional.empty();
    }
}
