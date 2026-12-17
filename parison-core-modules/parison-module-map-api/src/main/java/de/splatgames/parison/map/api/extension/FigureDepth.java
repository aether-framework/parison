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

package de.splatgames.parison.map.api.extension;

/**
 * How figures, such as a cutscene's actors, stand in a layer with a {@link LayerRole}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LayerRole.Builder#figures(FigureDepth)
 */
public enum FigureDepth {

    /**
     * The layer lies wholly below or above figures, by its place among the layers: the ground, roofs, tree tops.
     */
    FLAT,

    /**
     * Figures are sorted among the layer's objects by where their feet stand, so one walks in front of a tree and
     * behind it. Only object layers sort; a layer of another kind with the role is {@link #FLAT}.
     */
    SORTED
}
