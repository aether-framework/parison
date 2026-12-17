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

package de.splatgames.parison.map.service;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.MapCheck;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PassageKind;
import de.splatgames.parison.map.api.extension.PropertyContract;
import de.splatgames.parison.map.api.extension.TileDataKind;
import de.splatgames.parison.map.api.extension.WalkabilitySource;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What the modules enabled in a project contribute to the Map module, read once per use of the service.
 *
 * <p>Object kinds are found by their Tiled type, the first contribution by contributor id winning; layer roles by id,
 * with the built-in collision role first. A role's id is its contributor's id, a colon and its name.
 *
 * <p>Instances are immutable; they are confined to the use of the service that read them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapExtensions {

    /**
     * The object kinds by Tiled type.
     */
    @NotNull
    private final Map<String, Contributed<ObjectKind>> kindsByType;

    /**
     * The layer roles by id, the built-in role first.
     */
    @NotNull
    private final Map<String, LayerRole> roles;

    /**
     * Who contributed each role, by role id; the Map module for the built-in role.
     */
    @NotNull
    private final Map<String, String> roleContributors;

    /**
     * The extensions.
     */
    @NotNull
    private final Extensions extensions;

    /**
     * Reads the contributions.
     *
     * @param extensions the contributions of the project
     */
    MapExtensions(@NotNull final Extensions extensions) {
        this.extensions = extensions;
        this.kindsByType = new LinkedHashMap<>();
        for (final Contributed<ObjectKind> kind : extensions.of(MapApi.OBJECT_KINDS)) {
            this.kindsByType.putIfAbsent(kind.extension().tmxType(), kind);
        }
        this.roles = new LinkedHashMap<>();
        this.roleContributors = new LinkedHashMap<>();
        this.roles.put(LayerRole.COLLISION, LayerRole.COLLISION_ROLE);
        this.roleContributors.put(LayerRole.COLLISION, MapApi.ID.value());
        for (final Contributed<LayerRole> role : extensions.of(MapApi.LAYER_ROLES)) {
            final String id = role.contributor().value() + ":" + role.extension().name();
            if (this.roles.putIfAbsent(id, role.extension()) == null) {
                this.roleContributors.put(id, role.contributor().value());
            }
        }
    }

    /**
     * Tells whether these are the contributions of the given set, the same instance.
     *
     * @param contributions the contributions
     * @return {@code true} if they are
     */
    @SuppressWarnings("ReferenceEquality") // One document's pieces share one instance; equal ones are read anew.
    boolean holds(@NotNull final Extensions contributions) {
        return this.extensions == contributions;
    }

    /**
     * Returns the contributed kind an object is of.
     *
     * @param object the object
     * @return the contribution, or empty if the object's type names no kind
     */
    @NotNull
    Optional<Contributed<ObjectKind>> kindOf(@NotNull final MapObject object) {
        return this.kindOf(object.type());
    }

    /**
     * Returns the contributed kind of the objects with a Tiled type.
     *
     * @param type the type; empty for an object without one
     * @return the contribution, or empty if the type names no kind
     */
    @NotNull
    Optional<Contributed<ObjectKind>> kindOf(@NotNull final String type) {
        return type.isEmpty() ? Optional.empty() : Optional.ofNullable(this.kindsByType.get(type));
    }

    /**
     * Returns the id of the kind an object is of.
     *
     * @param object the object
     * @return the kind's id, or empty
     */
    @NotNull
    Optional<String> kindIdOf(@NotNull final MapObject object) {
        return this.kindOf(object).map(ObjectKind::idOf);
    }

    /**
     * Returns the role a layer of a map has: the role whose id is its class, else the first contributed role whose
     * names hold its name, that allows its kind and accepts the map, else the built-in role if its names hold it.
     *
     * <p>A contributed role is asked before the built-in one, so an engine module that knows what its collision layer
     * means, such as one that reads its objects as pixels, takes the layer over from the generic role, on its own maps
     * and for the layer kinds it reads.
     *
     * @param head  the map's head
     * @param layer the layer
     * @return the role's id, or empty
     */
    @NotNull
    Optional<String> roleOf(@NotNull final MapHead head, @NotNull final Layer layer) {
        if (this.roles.containsKey(layer.className())) {
            return Optional.of(layer.className());
        }
        for (final Map.Entry<String, LayerRole> role : this.roles.entrySet()) {
            if (!role.getKey().equals(LayerRole.COLLISION) && role.getValue().layerKinds().contains(layer.kind())
                    && recognizesOn(role.getValue(), head)
                    && LayerRole.recognizes(role.getKey(), role.getValue(), layer)) {
                return Optional.of(role.getKey());
            }
        }
        return LayerRole.recognizes(LayerRole.COLLISION, LayerRole.COLLISION_ROLE, layer)
                ? Optional.of(LayerRole.COLLISION) : Optional.empty();
    }

    /**
     * Asks a contributed role whether its names count on a map; a test that throws counts as no.
     *
     * @param role the role
     * @param head the map's head
     * @return whether the names count
     */
    private static boolean recognizesOn(@NotNull final LayerRole role, @NotNull final MapHead head) {
        try {
            return role.recognizesNamesOn(head);
        } catch (final RuntimeException exception) {
            return false;
        }
    }

    /**
     * Returns the layer roles by id.
     *
     * @return the roles, the built-in role first
     */
    @NotNull
    @Unmodifiable
    Map<String, LayerRole> roles() {
        return Collections.unmodifiableMap(this.roles);
    }

    /**
     * Returns who contributed a role.
     *
     * @param roleId the role's id
     * @return the contributor's module id, {@code core.map} for the built-in role
     */
    @NotNull
    String roleContributor(@NotNull final String roleId) {
        return this.roleContributors.getOrDefault(roleId, MapApi.ID.value());
    }

    /**
     * Returns the contributed property contracts.
     *
     * @return the contributions
     */
    @NotNull
    @Unmodifiable
    List<Contributed<PropertyContract>> contracts() {
        return this.extensions.of(MapApi.PROPERTY_CONTRACTS);
    }

    /**
     * Returns the contributed kinds of tile data.
     *
     * @return the contributions
     */
    @NotNull
    @Unmodifiable
    List<Contributed<TileDataKind>> tileData() {
        return this.extensions.of(MapApi.TILE_DATA);
    }

    /**
     * Returns the contributed checks.
     *
     * @return the contributions
     */
    @NotNull
    @Unmodifiable
    List<Contributed<MapCheck>> checks() {
        return this.extensions.of(MapApi.CHECKS);
    }

    /**
     * Returns the contributed walkability sources.
     *
     * @return the contributions
     */
    @NotNull
    @Unmodifiable
    List<Contributed<WalkabilitySource>> walkability() {
        return this.extensions.of(MapApi.WALKABILITY);
    }

    /**
     * Returns the contributed passage kinds.
     *
     * @return the contributions
     */
    @NotNull
    @Unmodifiable
    List<Contributed<PassageKind>> passages() {
        return this.extensions.of(MapApi.PASSAGES);
    }

    /**
     * Returns the contributed object kinds, each Tiled type once.
     *
     * @return the contributions in contributor order
     */
    @NotNull
    @Unmodifiable
    List<Contributed<ObjectKind>> kinds() {
        return List.copyOf(new ArrayList<>(this.kindsByType.values()));
    }
}
