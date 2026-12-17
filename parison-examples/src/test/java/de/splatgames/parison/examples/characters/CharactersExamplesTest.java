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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationQuery;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests of the characters module that extends maps, and of its compiled examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharactersExamplesTest {

    /**
     * The Map module as the integration sees it.
     */
    @NotNull
    private static final ModulePresence MAPS = new ModulePresence(MapApi.ID, SemanticVersion.parse("0.1.0"), "Maps",
            List.of(MapApi.OBJECT_KINDS, MapApi.PROPERTY_CONTRACTS, MapApi.LAYER_ROLES, MapApi.TILE_DATA,
                    MapApi.CHECKS, MapApi.WALKABILITY));

    @Test
    @DisplayName("the integration contributes to all six points of the Map module, and the module loads without it")
    void contributesToMaps() {
        final ModuleTester tester = ModuleTester.of(CharactersModule.class);

        final IntegrationOutcome outcome = tester.integrate(MAPS);
        final ModuleDefinition alone = tester.withoutModule(MapApi.ID);

        assertThat(outcome.failed()).isFalse();
        assertThat(outcome.contributions()).extracting(contribution -> contribution.point().id()).containsExactly(
                "core.map/object-kinds@1", "core.map/property-contracts@1", "core.map/layer-roles@1",
                "core.map/tile-data@1", "core.map/checks@1", "core.map/walkability@1");
        @SuppressWarnings("unchecked")
        final Contributed<ObjectKind> spot = (Contributed<ObjectKind>) outcome.contributions().getFirst();
        assertThat(ObjectKind.idOf(spot)).isEqualTo("acme.characters:npc-spot");
        assertThat(spot.extension().schema().defaults()).extracting(property -> property.value())
                .containsExactly("down");
        assertThat(alone.id()).isEqualTo(ModuleId.of("acme.characters"));
    }

    @Test
    @DisplayName("a schedule's locations are indexed as references to locations on their maps")
    void schedulesReferToLocations() {
        final CharacterPlaces.Schedule schedule = new CharacterPlaces.Schedule("Bram",
                LocationRef.of("map-1", "spot-1"), LocationRef.of("map-1", "spot-2"));
        final JsonNode encoded = CharacterPlaces.Schedule.CODEC.encodeStart(JsonNodeOps.INSTANCE, schedule)
                .result().orElseThrow();

        assertThat(References.find(CharacterPlaces.Schedule.CODEC, encoded).result().orElseThrow())
                .filteredOn(found -> found.kind().equals("core.map/location")).extracting(FoundReference::target)
                .containsExactly("map-1#spot-1", "map-1#spot-2");
    }

    @Test
    @DisplayName("a format reads the NPC spots through the Maps service, and nothing without it")
    void readsSpotsThroughTheService() {
        final Location spot = new Location(LocationRef.of("map-1", "spot-1"), "Harbor", "layer-1",
                MapObject.rectangle(1, "00001", 0, 0, 0, 0), Optional.of("acme.npc:npc-spot"), new CellPoint(0, 0));
        final Maps maps = (Maps) Proxy.newProxyInstance(Maps.class.getClassLoader(), new Class<?>[] {Maps.class},
                (proxy, method, arguments) -> method.getName().equals("locations")
                        && ((LocationQuery) arguments[0]).kinds().equals(List.of("acme.npc:npc-spot"))
                        ? List.of(new Location(spot.ref(), spot.mapName(), spot.layer(), new MapObject(0, 0, 1,
                        "00001", "Camp", "npc_spot", spot.object().shape(), 0, 0, 0, 0, true, 1.0, Optional.empty(),
                        List.of(), Optional.empty(), List.of(), Optional.empty()), spot.kind(), spot.cell()))
                        : List.of());
        final ServiceCall call = ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("acme.characters")),
                ProjectDocuments.none());
        final FormatContext context = FormatContext.of(Extensions.none(), ProjectDocuments.none(),
                Services.of(call, List.of(ServiceDefinition.of(MapApi.MAPS, "1.1", ignored -> maps))));

        assertThat(CharacterPlaces.spotNames(context)).containsExactly("Camp");
        assertThat(CharacterPlaces.spotNames(FormatContext.empty())).isEmpty();
    }
}
