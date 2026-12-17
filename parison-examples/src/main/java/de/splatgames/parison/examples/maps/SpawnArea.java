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

package de.splatgames.parison.examples.maps;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.examples.maps.api.MapsApi;
import de.splatgames.parison.module.api.comment.CommentAnchor;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.payload.PayloadType;

/**
 * The place a comment on an example map points at: a rectangle of cells, the comment anchor of the map's documents.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param x      the first column
 * @param y      the first row
 * @param width  the number of columns, at least 1
 * @param height the number of rows, at least 1
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SpawnArea(int x, int y, int width, int height) {

    /**
     * The payload type an area is stored as.
     */
    public static final PayloadType TYPE = PayloadType.of(MapsApi.ID, "area");

    /**
     * The current data version of areas.
     */
    public static final DataVersion CURRENT = new DataVersion(1);

    /**
     * The codec of an area in its current data version.
     */
    public static final Codec<SpawnArea> CODEC = RecordCodecs.derive(SpawnArea.class);

    /**
     * The comment anchor of the example maps.
     */
    public static final CommentAnchor<SpawnArea> ANCHOR = CommentAnchor.of(TYPE, CODEC);

    /**
     * Validates the size.
     *
     * @throws IllegalArgumentException if the width or the height is less than 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SpawnArea {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("An area is at least one cell, not " + width + " by " + height);
        }
    }
}
