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

package de.splatgames.parison.examples.tilemap;

import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The content of the example tileset: how many of its tiles are drawn and how many are still missing.
 *
 * @param drawn   the number of tiles that have an image
 * @param missing the number of tiles that still wait for one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Tileset(int drawn, int missing) {

    /**
     * Returns a tileset without tiles.
     *
     * @return the content of a new tileset
     */
    @NotNull
    public static Tileset empty() {
        return new Tileset(0, 0);
    }

    /**
     * Reports the tiles as one facet with a breakdown, which gives the tileset the default work queues.
     *
     * @return one plain facet named {@code tiles}
     */
    @NotNull
    public List<ProgressFacet> progress() {
        return List.of(ProgressFacet.of("tiles", Map.of(ProgressState.DONE, this.drawn,
                ProgressState.MISSING, this.missing)));
    }
}
