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

package de.splatgames.parison.map.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Optional;

/**
 * The inputs and outputs of the Map module's layer tools: {@link MapAgent#LAYER_ADD}, {@link MapAgent#LAYERS_CHANGE}
 * and {@link MapAgent#LAYER_REMOVE}.
 *
 * <p>The tools work as the layers panel of the map editor does. A layer is named by the id {@link MapAgent#MAP_READ}
 * lists; the layers of a list are drawn from the first to the last, so a layer is drawn over the layers before it.
 * Every call changes the map's layers as one step, all of its changes or none, which the agent's undo takes back as
 * one. A layer that is locked, by itself or by a group around it, is kept as a person left it: an agent may show or
 * hide it, but not rename, move, unlock or remove it, nor put a layer into a locked group.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LayerWriting {

    /**
     * The most layers one call of {@link MapAgent#LAYERS_CHANGE} changes.
     */
    public static final int MAX_CHANGES = 50;

    /**
     * The most characters of a layer's name or class.
     */
    public static final int MAX_NAME = 200;

    /**
     * The largest offset of a layer, in pixels, either way.
     */
    public static final int MAX_OFFSET = 1_000_000;

    /**
     * The largest parallax factor of a layer, either way.
     */
    public static final int MAX_PARALLAX = 1_000;

    /**
     * Prevents instantiation; the class only holds records.
     */
    private LayerWriting() {
    }

    /**
     * The kinds of layers an agent adds, those the layers panel offers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum NewLayerKind {

        /**
         * A tile layer as large as the map, to paint cells on.
         */
        TILES,

        /**
         * An object layer, to place objects on.
         */
        OBJECTS,

        /**
         * An image layer, without an image yet.
         */
        IMAGE,

        /**
         * A group, to hold other layers.
         */
        GROUP
    }

    /**
     * The input of {@link MapAgent#LAYER_ADD}.
     *
     * <p>The new layer goes right above {@code above}, in that layer's group; else at the top of the group
     * {@code into}; else at the top of the map. Naming both places is refused.
     *
     * @param map   the map's id
     * @param kind  the kind of the new layer
     * @param name  the name; absent for the name the editor gives, such as "Tile Layer 3"
     * @param above the layer the new one goes right above
     * @param into  the group the new layer goes into, at its top
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record AddLayer(@ToolField("Id of the map") String map,
                           @ToolField("Kind of the new layer") NewLayerKind kind,
                           @ToolField(value = "Name; absent for the name the map editor gives, such as \"Tile Layer "
                                   + "3\"", maxLength = MAX_NAME, example = "Roofs") Optional<String> name,
                           @ToolField("Id of the layer the new one goes right above, in its group; absent with "
                                   + "into absent for the top of the map") Optional<String> above,
                           @ToolField("Id of a group the new layer goes into, at its top; not with above")
                           Optional<String> into) {
    }

    /**
     * The output of {@link MapAgent#LAYER_ADD}.
     *
     * @param id    the new layer's stable id
     * @param tmxId the new layer's id in Tiled
     * @param name  the new layer's name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record LayerAdded(@ToolField("Stable id of the new layer, which the other tools take") String id,
                             @ToolField("Id of the new layer in Tiled") int tmxId,
                             @ToolField("Name of the new layer") String name) {
    }

    /**
     * The input of {@link MapAgent#LAYERS_CHANGE}.
     *
     * @param map     the map's id
     * @param changes the changes, applied in this order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ChangeLayers(@ToolField("Id of the map") String map,
                               @ToolField(value = "The changes, applied in this order, at most 50",
                                       maxItems = MAX_CHANGES) List<LayerChange> changes) {
    }

    /**
     * One change of a layer: only the values given change. A move names at most one of {@code moveAbove},
     * {@code moveBelow} and {@code moveInto}.
     *
     * @param layer     the layer's id
     * @param name      the new name
     * @param className the new class; empty for none
     * @param visible   whether the map shows the layer
     * @param locked    whether the layer is locked; an agent locks, only a person unlocks
     * @param opacity   the new opacity, from 0 to 1
     * @param offsetX   the new offset across, in pixels
     * @param offsetY   the new offset down, in pixels
     * @param parallaxX the new parallax factor across
     * @param parallaxY the new parallax factor down
     * @param tintColor the new tint as {@code #RRGGBB} or {@code #AARRGGBB}; empty for none
     * @param moveAbove the layer this one moves right above, into that layer's group
     * @param moveBelow the layer this one moves right below, into that layer's group
     * @param moveInto  the group this layer moves into, at its top
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record LayerChange(@ToolField("Id of the layer") String layer,
                              @ToolField(value = "New name", maxLength = MAX_NAME) Optional<String> name,
                              @ToolField(value = "New class; empty for none", maxLength = MAX_NAME)
                              Optional<String> className,
                              @ToolField("Whether the map shows the layer") Optional<Boolean> visible,
                              @ToolField("Whether the layer is locked; an agent may lock a layer, only a person "
                                      + "unlocks one") Optional<Boolean> locked,
                              @ToolField(value = "New opacity, from 0 to 1", min = 0, max = 1)
                              Optional<Double> opacity,
                              @ToolField(value = "New offset across, in pixels", min = -MAX_OFFSET, max = MAX_OFFSET)
                              Optional<Double> offsetX,
                              @ToolField(value = "New offset down, in pixels", min = -MAX_OFFSET, max = MAX_OFFSET)
                              Optional<Double> offsetY,
                              @ToolField(value = "New parallax factor across; 1 moves with the map",
                                      min = -MAX_PARALLAX, max = MAX_PARALLAX) Optional<Double> parallaxX,
                              @ToolField(value = "New parallax factor down; 1 moves with the map",
                                      min = -MAX_PARALLAX, max = MAX_PARALLAX) Optional<Double> parallaxY,
                              @ToolField(value = "New tint as #RRGGBB or #AARRGGBB; empty for none", maxLength = 9,
                                      example = "#ff8800") Optional<String> tintColor,
                              @ToolField("Id of a layer this one moves right above, into that layer's group")
                              Optional<String> moveAbove,
                              @ToolField("Id of a layer this one moves right below, into that layer's group")
                              Optional<String> moveBelow,
                              @ToolField("Id of a group this layer moves into, at its top") Optional<String> moveInto) {
    }

    /**
     * The output of {@link MapAgent#LAYERS_CHANGE}.
     *
     * @param changed   how many changes the call makes
     * @param unchanged how many changes asked for what the layer already was
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record LayersChanged(@ToolField("How many changes the call makes") int changed,
                                @ToolField("How many changes asked for what the layer already was") int unchanged) {
    }

    /**
     * The input of {@link MapAgent#LAYER_REMOVE}.
     *
     * @param map   the map's id
     * @param layer the layer's id; a group is removed with the layers it holds
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RemoveLayer(@ToolField("Id of the map") String map,
                              @ToolField("Id of the layer; a group goes with the layers it holds") String layer) {
    }

    /**
     * The output of {@link MapAgent#LAYER_REMOVE}.
     *
     * <p>The cells and objects of the removed layers leave the map with them; an undo of the agent's work brings the
     * layers back where they were, with what they held.
     *
     * @param removed the ids of the layers removed: the layer and, for a group, the layers it held
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record LayerRemoved(@ToolField("Ids of the layers removed, with their cells and objects: the layer and the "
            + "layers a group held") List<String> removed) {
    }
}
