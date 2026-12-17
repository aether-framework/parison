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

package de.splatgames.parison.module.api.fixture;

import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A document with a grid and an object set for the tests: a head with a size, the layer {@code ground} of the grid
 * kind {@link #TILES} and the layer {@code spots} of the object kind {@link #SPOTS}.
 *
 * @param head   the head
 * @param ground the tile layer
 * @param spots  the spots
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Plot(@NotNull Head head, @NotNull Grid ground, @NotNull ObjectSet<Spot> spots) {

    /**
     * The grid kind.
     */
    @NotNull
    public static final PartKind<GridChunk> TILES = Grid.kind("tiles");

    /**
     * The object kind.
     */
    @NotNull
    public static final PartKind<ObjectBucket<Spot>> SPOTS = ObjectSet.kind("spots", Spot.class);

    /**
     * The declaration, with rules: cells inside the head's size on the layer {@code ground}, spot names of at most
     * eight characters.
     */
    @NotNull
    public static final DocumentParts<Plot, Head> PARTS = DocumentParts.of(Head.class, Plot::split, Plot::assemble)
            .withGrid(TILES, (head, edit) -> !edit.layer().equals("ground") ? Optional.of("unknown-layer")
                    : edit.within(0, 0, head.width(), head.height()) ? Optional.empty() : Optional.of("out-of-bounds"))
            .withObjects(SPOTS, (head, edit) -> edit.after() != null && edit.after().name().length() > 8
                    ? Optional.of("name-too-long") : Optional.empty());

    /**
     * Splits a plot.
     *
     * @param plot the plot
     * @return its head and parts
     */
    @NotNull
    public static PartedContent<Head> split(@NotNull final Plot plot) {
        final PartedContent.Builder<Head> builder = PartedContent.builder(plot.head());
        plot.ground().toParts(builder, TILES, "ground");
        plot.spots().toParts(builder, SPOTS, "spots");
        return builder.build();
    }

    /**
     * Assembles a plot.
     *
     * @param content the head and parts
     * @return the plot
     */
    @NotNull
    public static Plot assemble(@NotNull final PartedContent<Head> content) {
        return new Plot(content.head(), Grid.fromParts(content, TILES, "ground"), ObjectSet.fromParts(content, SPOTS,
                "spots"));
    }

    /**
     * The head.
     *
     * @param width  the columns
     * @param height the rows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Head(int width, int height) {
    }

    /**
     * A named spot.
     *
     * @param name the name
     * @param x    the horizontal position
     * @param y    the vertical position
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Spot(@NotNull String name, double x, double y) implements Anchored {
    }
}
