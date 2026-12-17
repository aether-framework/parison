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

package de.splatgames.parison.examples.parts;

import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartedContent;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * The example board, a document stored in parts: a title and chunks of tiles by position.
 *
 * @param title the board's title
 * @param tiles the chunks by position, such as {@code 0,0}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Board(@NotNull String title, @NotNull Map<String, Tiles> tiles) {

    /**
     * Returns an empty board.
     *
     * @return a board without a title and without tiles
     */
    @NotNull
    public static Board empty() {
        return new Board("", Map.of());
    }

    /**
     * Splits a board into its head and one part per chunk.
     *
     * @param board the board
     * @return the head and the parts
     */
    @NotNull
    public static PartedContent<BoardHead> split(@NotNull final Board board) {
        final PartedContent.Builder<BoardHead> content = PartedContent.builder(new BoardHead(board.title()));
        board.tiles().forEach((position, tiles) -> content.part(BoardParts.TILES, BoardParts.TILES.key(position),
                tiles));
        return content.build();
    }

    /**
     * Assembles a board from its head and parts.
     *
     * @param content the head and the parts
     * @return the board
     */
    @NotNull
    public static Board assemble(@NotNull final PartedContent<BoardHead> content) {
        final Map<String, Tiles> tiles = new TreeMap<>();
        for (final Map.Entry<PartKey, Tiles> part : content.parts(BoardParts.TILES).entrySet()) {
            tiles.put(part.getKey().value().substring(BoardParts.TILES.name().length() + 1), part.getValue());
        }
        return new Board(content.head().title(), Map.copyOf(tiles));
    }
}
