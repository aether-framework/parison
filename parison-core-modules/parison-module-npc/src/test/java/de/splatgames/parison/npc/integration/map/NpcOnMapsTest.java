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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.placement.Placement;
import de.splatgames.parison.npc.api.schedule.Facing;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the object kinds the Characters module adds to maps and the reading of placements.
 *
 * @author Erik Pförtner
 */
@DisplayName("Characters on maps")
final class NpcOnMapsTest {

    /**
     * A map the check never looks into.
     */
    private static final TileMap NO_MAP = null;

    @Test
    @DisplayName("with the maps present the module contributes the placement and the stop spot, both locations")
    void contributesKinds() {
        final IntegrationOutcome outcome = ModuleTester.of(NpcModule.class).integrate(new ModulePresence(MapApi.ID,
                SemanticVersion.parse("0.1.0"), "Maps", List.of(MapApi.OBJECT_KINDS)));

        assertThat(outcome.failure()).isEmpty();
        final List<ObjectKind> kinds = new ArrayList<>();
        for (final Contributed<?> contribution : outcome.contributions()) {
            if (contribution.point().equals(MapApi.OBJECT_KINDS)) {
                kinds.add((ObjectKind) contribution.extension());
            }
        }
        assertThat(kinds).extracting(ObjectKind::name).containsExactly(Placement.KIND_NAME, NpcOnMaps.SPOT);
        assertThat(kinds).allMatch(ObjectKind::location);
        assertThat(kinds).extracting(ObjectKind::shapes).containsOnly(List.of(ObjectShape.POINT));
        assertThat(kinds.getFirst().tmxType()).isEqualTo(Placement.TMX_TYPE);
        assertThat(kinds.getFirst().schema().fields()).extracting(field -> field.name())
                .containsExactly(Placement.CHARACTER, Placement.ARCHETYPE, Placement.FACING);
        assertThat(kinds.getFirst().check()).isPresent();
    }

    @Test
    @DisplayName("a placement names a character or an archetype, never both, never none")
    void readsPlacements() {
        final String id = StableIds.next();

        assertThat(Placement.read(object(Property.string(Placement.CHARACTER, id),
                Property.string(Placement.FACING, "west")))).contains(
                Placement.of(de.splatgames.parison.npc.api.reference.CharacterRef.of(id), Optional.of(Facing.WEST)));
        assertThat(Placement.read(object(Property.string(Placement.ARCHETYPE, " " + id + " "))))
                .hasValueSatisfying(placement -> {
                    assertThat(placement.archetype()).isPresent();
                    assertThat(placement.facing()).isEmpty();
                    assertThat(placement.places(id)).isTrue();
                });
        assertThat(Placement.read(object())).isEmpty();
        assertThat(Placement.read(object(Property.string(Placement.CHARACTER, ""),
                Property.string(Placement.ARCHETYPE, "  ")))).isEmpty();
        assertThat(Placement.read(object(Property.string(Placement.CHARACTER, id),
                Property.string(Placement.ARCHETYPE, StableIds.next())))).isEmpty();
        assertThat(Placement.read(object(Property.string(Placement.CHARACTER, "Mira")))).isEmpty();
        assertThat(Placement.read(object(Property.string(Placement.CHARACTER, id),
                Property.string(Placement.FACING, "up")))).hasValueSatisfying(
                placement -> assertThat(placement.facing()).isEmpty());
    }

    @Test
    @DisplayName("the check reports exactly the placements that read as nobody, over random property sets")
    void checkAgreesWithReading() {
        final ObjectKind kind = NpcOnMaps.PLACEMENT_KIND;
        for (int seed = 1; seed <= 200; seed++) {
            final Random random = new Random(seed);
            final List<Property> properties = new ArrayList<>();
            final String[] values = {"", " ", StableIds.next(), "Mira", StableIds.next()};
            if (random.nextBoolean()) {
                properties.add(Property.string(Placement.CHARACTER, values[random.nextInt(values.length)]));
            }
            if (random.nextBoolean()) {
                properties.add(Property.string(Placement.ARCHETYPE, values[random.nextInt(values.length)]));
            }
            final MapObject object = object(properties.toArray(Property[]::new));
            final List<MapProblem> problems = kind.check().orElseThrow().check(object, NO_MAP);

            assertThat(problems.isEmpty()).as("seed %d: %s", seed, properties)
                    .isEqualTo(Placement.read(object).isPresent());
            assertThat(problems).hasSizeLessThanOrEqualTo(1);
        }
    }

    /**
     * Makes a point object with properties.
     *
     * @param properties the properties
     * @return the object
     */
    private static @NotNull MapObject object(@NotNull final Property... properties) {
        return new MapObject(16, 32, 1, "a", "", Placement.TMX_TYPE, ObjectShape.POINT, 0, 0,
                0, 0L, true, 1.0, Optional.empty(), List.of(), Optional.empty(), List.of(properties),
                Optional.empty());
    }
}
