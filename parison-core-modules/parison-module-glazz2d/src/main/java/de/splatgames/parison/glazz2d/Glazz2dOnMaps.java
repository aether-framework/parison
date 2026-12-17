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
package de.splatgames.parison.glazz2d;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.glazz2d.collision.FootWalkability;
import de.splatgames.parison.glazz2d.collision.MaskSidecar;
import de.splatgames.parison.glazz2d.contract.ContractChecks;
import de.splatgames.parison.glazz2d.world.WorldExport;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.TileDataKind;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What the Glazz2D module adds to the Map module: the engine's layer roles, the collision mask as tile data, the
 * walkability of the player's feet, the checks of the map contract, and the formats of the world and of the masks.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Glazz2dModule
 */
public final class Glazz2dOnMaps implements ModuleIntegration {

    /**
     * The data version of the Map module's documents the formats are written for.
     */
    @NotNull
    static final DataVersion MAP_DATA = new DataVersion(1);

    /**
     * Creates the integration.
     */
    public Glazz2dOnMaps() {
        // Stateless.
    }

    /**
     * Contributes the roles, the tile data, the walkability, the checks and the formats.
     *
     * @param spec the integration's declaration
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        Objects.requireNonNull(spec, "spec");
        for (final LayerRole role : Glazz2dRoles.ROLES.values()) {
            spec.contribute(MapApi.LAYER_ROLES, role);
        }
        spec.contribute(MapApi.TILE_DATA, TileDataKind.builder("mask")
                .displayName(Glazz2dRoles.text("Collision mask", "Kollisionsmaske", "当たり判定マスク"))
                .payload(Glazz2dModule.MASK)
                .build());
        spec.contribute(MapApi.WALKABILITY, new FootWalkability());
        spec.contribute(MapApi.CHECKS, new ContractChecks());
        spec.contributeFormat(MapApi.MAP, MAP_DATA, new WorldExport());
        spec.contributeFormat(MapApi.TILESET, MAP_DATA, new MaskSidecar());
    }

    /**
     * Names the integration.
     *
     * @return {@code Glazz2dOnMaps}
     */
    @NotNull
    @Override
    public String toString() {
        return "Glazz2dOnMaps";
    }
}
