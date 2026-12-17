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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.glazz2d.collision.MaskSidecar;
import de.splatgames.parison.glazz2d.engine.EngineFile;
import de.splatgames.parison.glazz2d.engine.EngineFileFormat;
import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.glazz2d.fixture.TestMaps;
import de.splatgames.parison.glazz2d.world.WorldExport;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.extension.FigureDepth;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.TileDataKind;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the module's declaration and its integration with the Map module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Glazz2dModuleTest {

    /**
     * An engine map's head: orthogonal, with the contract's marker property.
     */
    @NotNull
    private static final MapHead ENGINE = new TestMaps(4, 4).build().head();

    @Test
    @DisplayName("the module declares itself, its mask and engine payloads and a required dependency on the Map module")
    void declaresItself() {
        final ModuleDefinition definition = ModuleTester.of(Glazz2dModule.class).definition();

        assertThat(definition.id()).isEqualTo(Glazz2dModule.ID);
        assertThat(definition.version().toString()).isEqualTo("0.1.0");
        assertThat(definition.payloads()).extracting(payload -> payload.type().id())
                .containsExactly("core.glazz2d:mask", "core.glazz2d:engine");
    }

    @Test
    @DisplayName("the integration contributes eleven roles, the mask, walkability, a check and two formats")
    void integratesWithTheMapModule() {
        assertThat(Starely.GLAZZ.failure()).isEmpty();
        assertThat(Starely.GLAZZ.refused()).isEmpty();
        assertThat(Starely.GLAZZ.contributions()).filteredOn(contribution -> contribution.point()
                        .equals(MapApi.LAYER_ROLES)).extracting(contribution -> ((LayerRole) contribution.extension())
                        .name())
                .containsExactly("collision", "season-collision", "ambient", "ysort", "shown-in-dark", "season-layer",
                        "poi", "npc-spots", "lights", "forage", "cutscene-triggers");
        assertThat(Starely.GLAZZ.contributions()).filteredOn(contribution -> contribution.point()
                .equals(MapApi.TILE_DATA)).extracting(Contributed::extension).singleElement()
                .satisfies(kind -> assertThat(((TileDataKind) kind).payload()).contains(Glazz2dModule.MASK));
        assertThat(Starely.GLAZZ.contributions()).filteredOn(contribution -> contribution.point()
                .equals(MapApi.WALKABILITY)).hasSize(1);
        assertThat(Starely.GLAZZ.contributions()).filteredOn(contribution -> contribution.point()
                .equals(MapApi.CHECKS)).hasSize(1);
        assertThat(Starely.GLAZZ.formats()).extracting(ContributedFormat::name)
                .containsExactly(WorldExport.NAME, MaskSidecar.NAME);
    }

    @Test
    @DisplayName("figures are sorted among the standing sprites by day and at night, and in no other layer")
    void sortsFiguresAmongStandingSprites() {
        assertThat(Starely.GLAZZ.contributions()).filteredOn(contribution -> contribution.point()
                        .equals(MapApi.LAYER_ROLES)).extracting(contribution -> (LayerRole) contribution.extension())
                .filteredOn(role -> role.figures() == FigureDepth.SORTED).extracting(LayerRole::name)
                .containsExactly("ysort", "shown-in-dark");
    }

    @Test
    @DisplayName("the engine's data files are recognized by name and content and kept as they are, UTF-8 only")
    void keepsDataFiles() {
        final ModuleTester glazz = ModuleTester.of(Glazz2dModule.class);
        final byte[] text = "{\n \"seasons\": [\"spring\"],\r\n \"base\": \"spring\"\n}"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        final byte[] weather = "\uFEFF{\n \"overcast\": {\n  \"summer\": {}\n }\n}"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertThat(glazz.recognize("map/seasons.json", text)).extracting(ModuleTester.Recognized::format)
                .containsExactly(EngineFileFormat.NAME);
        assertThat(glazz.recognize("map/weather.json", weather)).hasSize(1);
        assertThat(glazz.recognize("map/items.json", text)).isEmpty();
        assertThat(glazz.recognize("godot/seasons.json", "[1,2,3]".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .isEmpty();
        assertThat(glazz.recognize("godot/weather.json", text)).isEmpty();
        assertThat(glazz.recognize("old/weather.json", "{\"r\u00e9gen\": {\"summer\": 1}}"
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1))).isEmpty();
        assertThat(glazz.recognize("map/seasons.json", "{ \"seasons\": \"\u00fc".getBytes(
                java.nio.charset.StandardCharsets.UTF_8))).hasSize(1);
        final EngineFile file = glazz.importFile(Glazz2dModule.DATA_FILE, "seasons.json", text);
        assertThat(glazz.export(Glazz2dModule.DATA_FILE, EngineFileFormat.NAME, file).bytes(EngineFileFormat.FILE))
                .isEqualTo(text);
        assertThat(new EngineFileFormat().read(de.splatgames.parison.module.api.format.FileSet.builder()
                .add(EngineFileFormat.FILE, new byte[] {(byte) 0xff, 0x7b}).build(), EngineFile.empty()).error())
                .hasValueSatisfying(message -> assertThat(message).contains("not UTF-8"));
    }

    @Test
    @DisplayName("roles recognize the engine's layer names, and a layer's class wins over its name")
    void recognizesLayers() {
        assertThat(Glazz2dRoles.roleOf(ENGINE, layer("Collision", ""))).contains("collision");
        assertThat(Glazz2dRoles.roleOf(ENGINE, layer("collision winter", ""))).contains("season-collision");
        assertThat(Glazz2dRoles.roleOf(ENGINE, layer("YSort Lanterns On", ""))).contains("shown-in-dark");
        assertThat(Glazz2dRoles.roleOf(ENGINE, layer("Walls", "core.glazz2d:collision"))).contains("collision");
        assertThat(Glazz2dRoles.roleOf(ENGINE, layer("Collision", "core.glazz2d:poi"))).contains("poi");
        assertThat(Glazz2dRoles.roleOf(ENGINE, layer("Background", ""))).isEmpty();
        assertThat(Glazz2dRoles.seasonOf(TestMaps.with(layer("Collision Fall", ""), "",
                List.of(Property.string("season", "fall")), Optional.empty()))).contains("fall");
        assertThat(Glazz2dRoles.seasonOf(layer("Collision Fall", ""))).isEmpty();
    }

    @Test
    @DisplayName("names count only on orthogonal maps, finite or infinite, with the contract's marker or the engine's "
            + "map class")
    void namesCountOnEngineMapsOnly() {
        final MapHead plain = new TestMaps(4, 4).plain().build().head();
        final MapHead iso = new TestMaps(4, 4).orientation("isometric").build().head();
        final MapHead classed = new TestMaps(4, 4).plain().mapClass(Glazz2dRoles.MAP_CLASS).build().head();
        final MapHead infinite = new TestMaps(4, 4).infinite().build().head();
        final Layer tiles = TestMaps.with(Layer.of("layer-2", 2, LayerKind.TILES, "Collision"), "", List.of(),
                Optional.empty());

        assertThat(Glazz2dRoles.isEngineMap(ENGINE)).isTrue();
        assertThat(Glazz2dRoles.isEngineMap(classed)).isTrue();
        assertThat(Glazz2dRoles.isEngineMap(infinite)).isTrue();
        assertThat(Glazz2dRoles.roleOf(infinite, layer("Collision", ""))).contains("collision");
        assertThat(Glazz2dRoles.isEngineMap(plain)).isFalse();
        assertThat(Glazz2dRoles.isEngineMap(iso)).isFalse();
        assertThat(Glazz2dRoles.roleOf(plain, layer("Collision", ""))).isEmpty();
        assertThat(Glazz2dRoles.roleOf(iso, layer("Collision", ""))).isEmpty();
        assertThat(Glazz2dRoles.roleOf(plain, layer("Walls", "core.glazz2d:collision"))).contains("collision");
        assertThat(Glazz2dRoles.roleOf(ENGINE, tiles)).isEmpty();
    }

    /**
     * Makes an object layer.
     *
     * @param name      the name
     * @param className the class
     * @return the layer
     */
    @NotNull
    private static Layer layer(@NotNull final String name, @NotNull final String className) {
        return TestMaps.with(Layer.of("layer-1", 1, LayerKind.OBJECTS, name), className, List.of(),
                Optional.empty());
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("the module declares its license and copyright")
    void declaresItsLicense() {
        final de.splatgames.parison.module.api.legal.ModuleLegal legal =
                de.splatgames.parison.module.api.ModuleDefinition.of(new Glazz2dModule()).legal().orElseThrow();

        org.assertj.core.api.Assertions.assertThat(legal.license()).contains("Apache-2.0");
        org.assertj.core.api.Assertions.assertThat(legal.copyright())
                .contains("2026 Splatgames.de Software and Contributors");
    }
}
