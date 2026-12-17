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

package de.splatgames.parison.examples.tiles;

import de.splatgames.parison.module.api.reference.AssetRef;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The content of an example tileset: a name and the image its tiles are cut from.
 *
 * <p>The image is a reference to a file of the project; the tileset also keeps the path its file named the image by,
 * so an export can still write it while the file is not there.
 *
 * @param name      the tileset's name
 * @param image     the image
 * @param imagePath the path the tileset's file named the image by when it was brought in; empty if it was made in
 *                  Parison
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Tileset(@NotNull String name, @NotNull AssetRef image, @NotNull String imagePath) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Tileset {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(imagePath, "imagePath");
    }

    /**
     * Returns a tileset that names no image yet.
     *
     * @return the content of a new tileset, whose image is a file that does not exist
     */
    @NotNull
    @Contract(pure = true)
    public static Tileset empty() {
        return new Tileset("", AssetRef.of(new UUID(0L, 0L)), "");
    }
}
