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

import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The content of an example map: the tileset it is painted with.
 *
 * @param tileset     the tileset document, as a reference, so an archive import that gives the tileset a new id
 *                    points the map at it; empty if the map names none
 * @param tilesetPath the path the map's file named the tileset by when it was brought in; empty if it was made in
 *                    Parison
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TiledMap(@NotNull Optional<DocumentRef> tileset, @NotNull String tilesetPath) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TiledMap {
        Objects.requireNonNull(tileset, "tileset");
        Objects.requireNonNull(tilesetPath, "tilesetPath");
    }

    /**
     * Returns a map without a tileset.
     *
     * @return the content of a new map
     */
    @NotNull
    @Contract(pure = true)
    public static TiledMap empty() {
        return new TiledMap(Optional.empty(), "");
    }
}
