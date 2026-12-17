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

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartedContent;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for documents stored in parts: {@link DocumentParts} and {@link PartedContent}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PartsExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private PartsExamples() {
    }

    /**
     * Declares the example board as a document stored in parts.
     *
     * @param module the specification to declare into
     */
    public static void declareParts(@NotNull final ModuleSpec module) {
        // @start region="declareParts"
        module.document(BoardParts.BOARD)
                .data(BoardParts.CURRENT, new BoardData())
                .initial(Board::empty)
                .parts(DocumentParts.of(BoardHead.class, Board::split, Board::assemble)
                        .withKind(BoardParts.TILES));
        // @end
    }

    /**
     * Builds the parted content of a board with two chunks.
     *
     * @return the content
     */
    @NotNull
    public static PartedContent<BoardHead> partedContent() {
        // @start region="partedContent"
        final PartedContent<BoardHead> content = PartedContent.builder(new BoardHead("Harbor"))
                .part(BoardParts.TILES, BoardParts.TILES.key("0,0"), new Tiles(List.of(1, 1, 2)))
                .part(BoardParts.TILES, BoardParts.TILES.key("1,0"), new Tiles(List.of(3)))
                .build();
        // @end
        return content;
    }
}
