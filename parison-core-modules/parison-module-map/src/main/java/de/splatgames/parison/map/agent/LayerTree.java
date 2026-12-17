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

package de.splatgames.parison.map.agent;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The layer tree of a map as the agent tools need it: every layer by id with the group it is in, and whether it is
 * locked, itself or by a group around it, as the map's rules refuse edits of a locked layer.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LayerTree {

    /**
     * Every layer in drawing order, a group before the layers inside it.
     */
    @NotNull
    @Unmodifiable
    private final List<Layer> layers;

    /**
     * The id of the group each layer inside a group is in.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, String> groups;

    /**
     * The ids of the layers that are locked, themselves or by a group around them.
     */
    @NotNull
    @Unmodifiable
    private final Set<String> locked;

    /**
     * Reads the layer tree of a map's head.
     *
     * @param head the head
     * @throws NullPointerException if {@code head} is {@code null}
     */
    public LayerTree(@NotNull final MapHead head) {
        Objects.requireNonNull(head, "head");
        final List<Layer> all = new ArrayList<>();
        final Map<String, String> parents = new HashMap<>();
        final Set<String> lockedIds = new HashSet<>();
        walk(head.layers(), null, false, all, parents, lockedIds);
        this.layers = List.copyOf(all);
        this.groups = Map.copyOf(parents);
        this.locked = Set.copyOf(lockedIds);
    }

    /**
     * Returns every layer in drawing order, a group before the layers inside it.
     *
     * @return the layers
     */
    @NotNull
    @Unmodifiable
    public List<Layer> layers() {
        return this.layers;
    }

    /**
     * Returns the group a layer is in.
     *
     * @param id the layer's id
     * @return the group's id, or empty at the top
     */
    @NotNull
    public Optional<String> group(@NotNull final String id) {
        return Optional.ofNullable(this.groups.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Tells whether a layer is locked, itself or by a group around it.
     *
     * @param id the layer's id
     * @return {@code true} if nobody may change it
     */
    public boolean locked(@NotNull final String id) {
        return this.locked.contains(Objects.requireNonNull(id, "id"));
    }

    /**
     * Returns a layer of a kind that a tool may read.
     *
     * @param id    the layer's id
     * @param kinds the kinds the tool works on
     * @return the layer
     * @throws ToolFailure if the map has no layer with the id, or it is of another kind
     */
    @NotNull
    public Layer require(@NotNull final String id, @NotNull final LayerKind... kinds) throws ToolFailure {
        Objects.requireNonNull(id, "id");
        for (final Layer layer : this.layers) {
            if (layer.id().equals(id)) {
                for (final LayerKind kind : kinds) {
                    if (layer.kind() == kind) {
                        return layer;
                    }
                }
                throw new ToolFailure("The layer " + id + " (\"" + layer.name() + "\") is "
                        + (layer.kind() == LayerKind.OBJECTS || layer.kind() == LayerKind.IMAGE ? "an " : "a ")
                        + kindName(layer.kind()) + " layer; this tool works on "
                        + kindsText(kinds) + " layers");
            }
        }
        throw new ToolFailure("The map has no layer " + id + "; map_read lists its layers");
    }

    /**
     * Returns a layer of a kind that a tool may change.
     *
     * @param id    the layer's id
     * @param kinds the kinds the tool works on
     * @return the layer
     * @throws ToolFailure if the map has no layer with the id, it is of another kind, or it is locked
     */
    @NotNull
    public Layer requireWritable(@NotNull final String id, @NotNull final LayerKind... kinds) throws ToolFailure {
        final Layer layer = this.require(id, kinds);
        if (this.locked(id)) {
            throw new ToolFailure("The layer " + id + " (\"" + layer.name() + "\") is locked; a person unlocks it "
                    + "in the map before anyone may change it");
        }
        return layer;
    }

    /**
     * Returns the grid kind of a tile or data layer.
     *
     * @param layer the layer
     * @return {@link MapApi#TILES} or {@link MapApi#DATA}
     * @throws IllegalArgumentException if the layer holds no cells
     */
    @NotNull
    public static PartKind<GridChunk> gridKind(@NotNull final Layer layer) {
        return switch (layer.kind()) {
            case TILES -> MapApi.TILES;
            case DATA -> MapApi.DATA;
            default -> throw new IllegalArgumentException("The layer " + layer.id() + " holds no cells");
        };
    }

    /**
     * Walks a list of layers and the groups inside it.
     *
     * @param layers  the layers
     * @param group   the id of the group they are in, or {@code null} at the top
     * @param inside  whether a group around them is locked
     * @param all     collects every layer
     * @param parents collects the group of each layer inside one
     * @param locked  collects the ids of locked layers
     */
    private static void walk(@NotNull final List<Layer> layers,
                             @Nullable final String group,
                             final boolean inside,
                             @NotNull final List<Layer> all,
                             @NotNull final Map<String, String> parents,
                             @NotNull final Set<String> locked) {
        for (final Layer layer : layers) {
            all.add(layer);
            if (group != null) {
                parents.put(layer.id(), group);
            }
            final boolean isLocked = inside || layer.locked();
            if (isLocked) {
                locked.add(layer.id());
            }
            walk(layer.layers(), layer.id(), isLocked, all, parents, locked);
        }
    }

    /**
     * Names a kind of layer for a message.
     *
     * @param kind the kind
     * @return its name, such as {@code tile}
     */
    @NotNull
    private static String kindName(@NotNull final LayerKind kind) {
        return switch (kind) {
            case TILES -> "tile";
            case OBJECTS -> "object";
            case IMAGE -> "image";
            case GROUP -> "group";
            case DATA -> "data";
        };
    }

    /**
     * Names kinds of layers for a message.
     *
     * @param kinds the kinds
     * @return the kinds in lower case, joined with "or"
     */
    @NotNull
    private static String kindsText(@NotNull final LayerKind... kinds) {
        final List<String> names = new ArrayList<>();
        for (final LayerKind kind : kinds) {
            names.add(kindName(kind));
        }
        return String.join(" or ", names);
    }
}
