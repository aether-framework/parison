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

package de.splatgames.parison.map.api.tileset;

import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A tileset a map uses, with the first gid its tiles have in the map: a tileset document, or a tileset embedded in
 * the map.
 *
 * <p>The tile of a cell is found in the tileset with the largest first gid at or below the cell's gid, without its
 * flip bits; gaps between tilesets are kept as written. An external tileset names its document in
 * {@link #tileset()} and keeps the path as written in {@link #source()}, so a tileset whose file was not brought in
 * still writes its path back; an embedded tileset has its content in {@link #embedded()} and no source.
 *
 * <h2>Range</h2>
 * The gids the map may use from the tileset are {@code firstGid} up to, but not including, the smaller of
 * {@code firstGid + tileCount} and the next tileset's first gid. {@link #tileCount()} is the tile count the tileset
 * had when the map took it (from the embedded tileset, or from the tileset document when the map was brought in); 0
 * means it is not known, and then the range ends only at the next tileset. A tileset that grows later keeps this
 * range in the map until the map takes the new count; cells are never renumbered behind the map's back.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param firstGid  the gid of the tileset's first tile in the map, at least 1
 * @param source    the path of the tileset's file as written, relative to the map's; empty when embedded
 * @param tileset   the tileset document the path names, if it names one
 * @param embedded  the tileset, if the map embeds it
 * @param tileCount the tiles the map may use from the tileset, or 0 if not known
 * @param form      how the file wrote the {@code <tileset>} element of the map, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tileset
 */
public record TilesetUse(int firstGid,
                         @NotNull String source,
                         @NotNull Optional<DocumentRef> tileset,
                         @NotNull Optional<Tileset> embedded,
                         int tileCount,
                         @NotNull Optional<SourceForm> form) {

    /**
     * The greatest gid without flip bits: Tiled keeps the top four bits of a cell for flips and rotations.
     */
    public static final int MAX_GID = 0x0FFF_FFFF;

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if the first gid is below 1 or above {@link #MAX_GID}, or the tile count is
     *                                  negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TilesetUse {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(tileset, "tileset");
        Objects.requireNonNull(embedded, "embedded");
        Objects.requireNonNull(form, "form");
        if (firstGid < 1 || firstGid > MAX_GID) {
            throw new IllegalArgumentException("A first gid lies from 1 to " + MAX_GID + ", not " + firstGid);
        }
        if (tileCount < 0) {
            throw new IllegalArgumentException("A tile count is at least 0, not " + tileCount);
        }
    }

    /**
     * Returns a copy with another first gid.
     *
     * @param newFirstGid the first gid
     * @return the copy
     * @throws IllegalArgumentException if the first gid is out of range
     */
    @NotNull
    @Contract("_ -> new")
    public TilesetUse withFirstGid(final int newFirstGid) {
        return new TilesetUse(newFirstGid, this.source, this.tileset, this.embedded, this.tileCount, this.form);
    }

    /**
     * Returns a copy with another tile count.
     *
     * @param newTileCount the tiles the map may use from the tileset, or 0 if not known
     * @return the copy
     * @throws IllegalArgumentException if the count is negative
     */
    @NotNull
    @Contract("_ -> new")
    public TilesetUse withTileCount(final int newTileCount) {
        return new TilesetUse(this.firstGid, this.source, this.tileset, this.embedded, newTileCount, this.form);
    }
}
