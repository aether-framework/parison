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


package de.splatgames.parison.npc.integration.map;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.placement.Placement;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What the Characters module adds to maps: the object kind that places a character or an archetype's instance, and
 * the spot a schedule stop moved onto open ground stands on.
 *
 * <p>Both kinds are points and locations, so schedules point at them and other modules find them through the maps'
 * locations; see {@link Placement} for reading placements.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NpcOnMaps implements ModuleIntegration {

    /**
     * The name of the stop spot kind.
     */
    @NotNull
    public static final String SPOT = "spot";

    /**
     * The kind that places a character or an archetype's instance; its check reports an object that names nobody or
     * both.
     */
    @NotNull
    public static final ObjectKind PLACEMENT_KIND = ObjectKind.builder(Placement.KIND_NAME)
            .displayName(text("Character", "Figur", "キャラクター"))
            .icon("user-round")
            .shapes(ObjectShape.POINT)
            .tmxType(Placement.TMX_TYPE)
            .location()
            .schema(PropertySchema.builder()
                    .reference(Placement.CHARACTER, NpcApi.CHARACTER_KIND)
                    .label(text("Character", "Figur", "キャラクター"))
                    .reference(Placement.ARCHETYPE, NpcApi.ARCHETYPE_KIND)
                    .label(text("Archetype", "Vorlage", "テンプレート"))
                    .enumeration(Placement.FACING, "north", "east", "south", "west")
                    .label(text("Faces", "Blickt nach", "向き"))
                    .build())
            .check(new PlacementCheck())
            .build();

    /**
     * The kind of a spot a schedule stop stands on when it was moved onto open ground.
     */
    @NotNull
    public static final ObjectKind SPOT_KIND = ObjectKind.builder(SPOT)
            .displayName(text("Stop spot", "Haltepunkt", "立ち寄り地点"))
            .icon("footprints")
            .shapes(ObjectShape.POINT)
            .tmxType("npc_spot")
            .location()
            .build();

    /**
     * Creates the integration; the module's declaration creates it in a lambda.
     */
    public NpcOnMaps() {
        // Stateless.
    }

    /**
     * Contributes the placement and the stop spot kinds.
     *
     * @param spec the integration's declaration
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        Objects.requireNonNull(spec, "spec");
        spec.contribute(MapApi.OBJECT_KINDS, PLACEMENT_KIND);
        spec.contribute(MapApi.OBJECT_KINDS, SPOT_KIND);
    }

    /**
     * Names the integration.
     *
     * @return {@code NpcOnMaps}
     */
    @NotNull
    @Override
    public String toString() {
        return "NpcOnMaps";
    }

    /**
     * Makes a text in English, German and Japanese.
     *
     * @param english  the English text
     * @param german   the German text
     * @param japanese the Japanese text
     * @return the text
     */
    @NotNull
    static LocalizedText text(@NotNull final String english, @NotNull final String german,
                              @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }
}
