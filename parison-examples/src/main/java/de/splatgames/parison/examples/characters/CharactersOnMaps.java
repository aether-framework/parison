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

package de.splatgames.parison.examples.characters;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.extension.FigureDepth;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PropertyContract;
import de.splatgames.parison.map.api.extension.TileDataKind;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.schema.Unit;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The characters module's integration with the Map module: what it contributes to maps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharactersOnMaps implements ModuleIntegration {

    /**
     * The collision masks the module keeps on tiles.
     */
    @NotNull
    static final PayloadType MASK = CharactersModule.MASK;

    /**
     * Creates the integration.
     */
    public CharactersOnMaps() {
        // Stateless.
    }

    /**
     * Contributes an object kind, a contract, a layer role, tile data, a check and a walkability source.
     *
     * @param spec the specification
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        // @start region="objectKind"
        spec.contribute(MapApi.OBJECT_KINDS, ObjectKind.builder("npc-spot")
                .displayName(LocalizedText.of("NPC spot", Map.of("de", "NPC-Platz", "ja", "NPC の位置")))
                .icon("user-round")
                .shapes(ObjectShape.POINT)
                .location()
                .schema(PropertySchema.builder()
                        .text("character").required()
                        .enumeration("face", "down", "up", "left", "right").defaultValue("down")
                        .integer("wait").unit(Unit.SECONDS).range(0, 600)
                        .build())
                .build());
        // @end
        // @start region="propertyContract"
        spec.contribute(MapApi.PROPERTY_CONTRACTS, PropertyContract.forLayers(PropertySchema.builder()
                        .bool("sort-by-y").defaultValue(true)
                        .build())
                .roles("acme.engine:ysort")
                .group(LocalizedText.of("Sorting"))
                .build());
        // @end
        // @start region="layerRole"
        spec.contribute(MapApi.LAYER_ROLES, LayerRole.builder("ysort")
                .displayName(LocalizedText.of("Sorted by y", Map.of("de", "Nach y sortiert")))
                .layerKinds(LayerKind.OBJECTS)
                .maxPerMap(1)
                .names("YSort")
                .figures(FigureDepth.SORTED)
                .build());
        // @end
        // @start region="tileDataKind"
        spec.contribute(MapApi.TILE_DATA, TileDataKind.builder("mask")
                .displayName(LocalizedText.of("Collision mask"))
                .payload(MASK)
                .build());
        // @end
        // @start region="mapCheck"
        spec.contribute(MapApi.CHECKS, context -> context.map().head().layers().isEmpty()
                ? List.of(MapProblem.of(MapProblem.Severity.WARNING, "no-layers",
                        LocalizedText.of("The map is empty")))
                : List.of());
        // @end
        // @start region="walkabilitySource"
        spec.contribute(MapApi.WALKABILITY, (context, walker, cells) -> {
            if (!walker.kind().equals("boat")) {
                cells.block(cells.area().x(), cells.area().y());
            }
        });
        // @end
    }
}
