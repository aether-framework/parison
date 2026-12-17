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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of the Map module's extension point types: their builders, defaults, descriptions and rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExtensionTypesTest {

    @Test
    @DisplayName("an object kind with only a name takes every default, and its description names them all")
    void objectKindDefaults() {
        final ObjectKind kind = ObjectKind.builder("chest").build();

        assertThat(kind.displayName().text()).isEqualTo("chest");
        assertThat(kind.icon()).isEqualTo("map-pin");
        assertThat(kind.shapes()).containsExactly(ObjectShape.values());
        assertThat(kind.defaultShape()).isEqualTo(ObjectShape.POINT);
        assertThat(kind.tmxType()).isEqualTo("chest");
        assertThat(kind.location()).isFalse();
        assertThat(kind.schema()).isEqualTo(PropertySchema.EMPTY);
        assertThat(kind.payload()).isEmpty();
        assertThat(kind.check()).isEmpty();
        assertThat(kind.describe().toString()).isEqualTo("{\"name\":\"chest\",\"displayName\":{\"en\":\"chest\"},"
                + "\"icon\":\"map-pin\",\"shapes\":[\"rectangle\",\"ellipse\",\"point\",\"polygon\",\"polyline\","
                + "\"text\",\"capsule\"],\"defaultShape\":\"point\",\"tmxType\":\"chest\",\"location\":false,"
                + "\"schema\":{\"closed\":false,\"fields\":[]}}");
        assertThat(kind.toString()).isEqualTo("ObjectKind[chest as chest]");
    }

    @Test
    @DisplayName("an object kind keeps what it is given and describes its payload and schema")
    void objectKind() {
        final ObjectKind kind = ObjectKind.builder("npc-spot")
                .displayName(LocalizedText.of("NPC spot", Map.of("de", "NPC-Platz")))
                .icon("user-round")
                .shapes(ObjectShape.RECTANGLE, ObjectShape.ELLIPSE)
                .tmxType("npc_spot")
                .location()
                .schema(PropertySchema.builder().text("character").build())
                .payload(PayloadType.of(ModuleId.of("acme.npc"), "spot"))
                .build();

        assertThat(kind.defaultShape()).isEqualTo(ObjectShape.RECTANGLE);
        assertThat(kind.describe().toString()).isEqualTo("{\"name\":\"npc-spot\",\"displayName\":{\"en\":"
                + "\"NPC spot\",\"de\":\"NPC-Platz\"},\"icon\":\"user-round\",\"shapes\":[\"rectangle\","
                + "\"ellipse\"],\"defaultShape\":\"rectangle\",\"tmxType\":\"npc_spot\",\"location\":true,"
                + "\"schema\":{\"closed\":false,\"fields\":[{\"name\":\"character\",\"type\":\"text\"}]},"
                + "\"payload\":\"acme.npc:spot\"}");
        assertThat(ObjectKind.idOf(Contributed.of(MapApi.OBJECT_KINDS, ModuleId.of("acme.npc"), kind)))
                .isEqualTo("acme.npc:npc-spot");
    }

    @Test
    @DisplayName("an object kind refuses a bad name, icon, Tiled type, no shapes and a default shape it does not allow")
    void objectKindRules() {
        assertThatThrownBy(() -> ObjectKind.builder("NPC")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("npc-spot");
        assertThatThrownBy(() -> ObjectKind.builder("a".repeat(49))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ObjectKind.builder("a--b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ObjectKind.builder("a").icon("Map Pin")).isInstanceOf(
                IllegalArgumentException.class);
        assertThatThrownBy(() -> ObjectKind.builder("a").tmxType(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ObjectKind.builder("a").shapes()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ObjectKind.builder("a").shapes(ObjectShape.POINT).defaultShape(ObjectShape.TEXT)
                .build()).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("text");
        assertThatThrownBy(() -> ObjectKind.builder(null)).isInstanceOf(NullPointerException.class);
        assertThat(ObjectKind.builder("a".repeat(48)).build().name()).hasSize(48);
    }

    @Test
    @DisplayName("a contract applies to the layers its kinds and roles admit, and only layer contracts name them")
    void propertyContracts() {
        final PropertyContract contract = PropertyContract.forLayers(PropertySchema.builder().bool("sorted").build())
                .roles("acme.engine:ysort").layerKinds(LayerKind.OBJECTS).group(LocalizedText.of("Sorting")).build();

        assertThat(contract.appliesToLayer(LayerKind.OBJECTS, Optional.of("acme.engine:ysort"))).isTrue();
        assertThat(contract.appliesToLayer(LayerKind.TILES, Optional.of("acme.engine:ysort"))).isFalse();
        assertThat(contract.appliesToLayer(LayerKind.OBJECTS, Optional.empty())).isFalse();
        assertThat(PropertyContract.forLayers(PropertySchema.EMPTY).build().appliesToLayer(LayerKind.IMAGE,
                Optional.empty())).isTrue();
        assertThat(PropertyContract.forMap(PropertySchema.EMPTY).build().appliesToLayer(LayerKind.IMAGE,
                Optional.empty())).isFalse();
        assertThat(contract.describe().toString()).isEqualTo("{\"target\":\"layer\",\"roles\":["
                + "\"acme.engine:ysort\"],\"layerKinds\":[\"objects\"],\"group\":{\"en\":\"Sorting\"},\"schema\":"
                + "{\"closed\":false,\"fields\":[{\"name\":\"sorted\",\"type\":\"bool\"}]}}");
        assertThat(PropertyContract.forTiles(PropertySchema.EMPTY).build().describe().toString())
                .isEqualTo("{\"target\":\"tile\",\"schema\":{\"closed\":false,\"fields\":[]}}");
        assertThat(PropertyContract.forTilesets(PropertySchema.EMPTY).build().target())
                .isEqualTo(PropertyContract.Target.TILESET);
        assertThatThrownBy(() -> PropertyContract.forMap(PropertySchema.EMPTY).roles("x").build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a layer has a role by its class first, else by a name compared ignoring case")
    void layerRoles() {
        final LayerRole role = LayerRole.builder("ysort").names("YSort", "Sorted").layerKinds(LayerKind.OBJECTS)
                .maxPerMap(1).build();

        assertThat(LayerRole.recognizes("acme:ysort", role, Layer.of("a", 1, LayerKind.OBJECTS, " ysort "))).isTrue();
        assertThat(LayerRole.recognizes("acme:ysort", role, Layer.of("a", 1, LayerKind.OBJECTS, "Trees"))).isFalse();
        assertThat(LayerRole.recognizes(LayerRole.COLLISION, LayerRole.COLLISION_ROLE,
                Layer.of("a", 1, LayerKind.DATA, "Collision"))).isTrue();
        assertThat(role.describe().toString()).isEqualTo("{\"name\":\"ysort\",\"displayName\":{\"en\":\"ysort\"},"
                + "\"layerKinds\":[\"objects\"],\"maxPerMap\":1,\"names\":[\"YSort\",\"Sorted\"],\"schema\":"
                + "{\"closed\":false,\"fields\":[]}}");
        assertThat(LayerRole.builder("any").build().layerKinds()).containsExactly(LayerKind.values());
        assertThatThrownBy(() -> LayerRole.builder("a").maxPerMap(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LayerRole.builder("a").names(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LayerRole.builder("a").layerKinds()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a role says whether figures are sorted among its objects, and the browser hears of it only then")
    void roleOfFigures() {
        final LayerRole flat = LayerRole.builder("ground").build();
        final LayerRole sorted = LayerRole.builder("ysort").figures(FigureDepth.SORTED).build();

        assertThat(flat.figures()).isEqualTo(FigureDepth.FLAT);
        assertThat(flat.describe().has("figures")).isFalse();
        assertThat(sorted.figures()).isEqualTo(FigureDepth.SORTED);
        assertThat(sorted.describe().path("figures").asString()).isEqualTo("sorted");
        assertThat(LayerRole.builder("pair").layerKinds(LayerKind.OBJECTS, LayerKind.TILES)
                .figures(FigureDepth.SORTED).build().figures()).isEqualTo(FigureDepth.SORTED);
    }

    @Test
    @DisplayName("a role without object layers cannot sort figures, whichever was said first")
    void roleOfFiguresNeedsObjects() {
        assertThatThrownBy(() -> LayerRole.builder("roofs").figures(FigureDepth.SORTED).layerKinds(LayerKind.TILES)
                .build()).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("roofs");
        assertThatThrownBy(() -> LayerRole.builder("roofs").layerKinds(LayerKind.TILES).figures(FigureDepth.SORTED)
                .build()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LayerRole.builder("roofs").figures(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("tile data lives in properties without a payload type and in a payload with one")
    void tileData() {
        final TileDataKind tags = TileDataKind.builder("tags").schema(PropertySchema.builder().bool("water").build())
                .build();
        final TileDataKind mask = TileDataKind.builder("mask").displayName(LocalizedText.of("Mask"))
                .payload(PayloadType.of(ModuleId.of("acme.engine"), "mask")).build();

        assertThat(tags.form()).isEqualTo(TileDataKind.Form.PROPERTIES);
        assertThat(mask.form()).isEqualTo(TileDataKind.Form.PAYLOAD);
        assertThat(mask.describe().toString()).isEqualTo("{\"name\":\"mask\",\"displayName\":{\"en\":\"Mask\"},"
                + "\"form\":\"payload\",\"payload\":\"acme.engine:mask\",\"schema\":{\"closed\":false,"
                + "\"fields\":[]}}");
        assertThat(mask.toString()).isEqualTo("TileDataKind[mask payload]");
    }

    @Test
    @DisplayName("the six points belong to the Map module, and its four first are described for the browser")
    void points() {
        assertThat(List.of(MapApi.OBJECT_KINDS, MapApi.PROPERTY_CONTRACTS, MapApi.LAYER_ROLES, MapApi.TILE_DATA,
                MapApi.CHECKS, MapApi.WALKABILITY)).extracting(point -> point.id()).containsExactly(
                "core.map/object-kinds@1", "core.map/property-contracts@1", "core.map/layer-roles@1",
                "core.map/tile-data@1", "core.map/checks@1", "core.map/walkability@1");
    }
}
