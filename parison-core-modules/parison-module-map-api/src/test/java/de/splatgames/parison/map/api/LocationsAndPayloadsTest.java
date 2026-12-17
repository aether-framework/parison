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

package de.splatgames.parison.map.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests of {@link LocationRef}, the place records of the service and the payloads of objects and tiles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LocationsAndPayloadsTest {

    /**
     * Reads JSON text.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * A payload type of a test contributor.
     */
    @NotNull
    private static final PayloadType SPOT = PayloadType.of(ModuleId.of("acme.npc"), "spot");

    /**
     * A record of another module that stores a location.
     *
     * @param character the character's name
     * @param morning   where the character stands in the morning
     */
    public record Schedule(@NotNull String character, @NotNull LocationRef morning) {
        /**
         * The derived codec.
         */
        @NotNull
        public static final Codec<Schedule> CODEC = RecordCodecs.derive(Schedule.class);
    }

    @Test
    @DisplayName("a location reference is stored with its map's document mark and indexed by map and object")
    void locationReferences() {
        final Schedule schedule = new Schedule("Bram", LocationRef.of("map-1", "obj-2"));
        final JsonNode encoded = Schedule.CODEC.encodeStart(JsonNodeOps.INSTANCE, schedule).result().orElseThrow();

        assertThat(encoded.toString()).isEqualTo("{\"character\":\"Bram\",\"morning\":{\"map\":{\"document\":"
                + "\"map-1\"},\"object\":\"obj-2\"}}");
        assertThat(References.find(Schedule.CODEC, encoded).result().orElseThrow())
                .extracting(FoundReference::kind, FoundReference::target)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("document", "map-1"),
                        org.assertj.core.groups.Tuple.tuple("core.map/location", "map-1#obj-2"));
        assertThat(Schedule.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(schedule);
    }

    @Test
    @DisplayName("an object's string property naming a map and an object, nested ones too, is indexed as a location")
    void locationProperties() {
        final String map = "019a0000-0000-7000-8000-00000000aa01";
        final Property walks = Property.string("walks", map + "#door");
        final Property route = new Property("route", "class", Optional.of("Route"), "",
                List.of(Property.string("end", map + "#well")), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty());
        final Property stops = new Property("stops", "list", Optional.empty(), "", List.of(),
                List.of(Property.string("", map + "#inn")), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty());
        final MapObject spot = new MapObject(0.0, 0.0, 1, "00001", "", "", ObjectShape.POINT, 0.0, 0.0, 0.0, 0L, true,
                1.0, Optional.empty(), List.of(), Optional.empty(), List.of(walks, route, stops,
                Property.string("key", "C#major"), Property.string("tag", map + "#"),
                Property.of("count", "int", map + "#door"), Property.string("note", "map-1#obj-2")),
                Optional.empty(), List.of());
        final JsonNode encoded = MapObject.CODEC.encodeStart(JsonNodeOps.INSTANCE, spot).result().orElseThrow();

        assertThat(References.find(MapObject.CODEC, encoded).result().orElseThrow())
                .extracting(FoundReference::kind, FoundReference::target, FoundReference::path)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("core.map/location", map + "#door", "/properties/0"),
                        org.assertj.core.groups.Tuple.tuple("core.map/location", map + "#well",
                                "/properties/1/members/0"),
                        org.assertj.core.groups.Tuple.tuple("core.map/location", map + "#inn",
                                "/properties/2/items/0"));
        assertThat(MapObject.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(spot);
        assertThat(walks.location()).contains(LocationRef.of(map, "door"));
        assertThat(Property.string("key", "C#major").location()).isEmpty();
        assertThat(Property.of("count", "int", map + "#door").location()).isEmpty();
    }

    @Test
    @DisplayName("a target reads back as its reference, and malformed targets and ids are refused")
    void parsesTargets() {
        assertThat(LocationRef.parse("map-1#obj-2")).contains(LocationRef.of("map-1", "obj-2"));
        assertThat(LocationRef.parse("map-1")).isEmpty();
        assertThat(LocationRef.parse("#obj")).isEmpty();
        assertThat(LocationRef.parse("map#")).isEmpty();
        assertThat(LocationRef.parse("a#b#c")).isEmpty();
        assertThat(LocationRef.of("m", "o").toString()).isEqualTo("m#o");
        assertThatThrownBy(() -> LocationRef.of("m", " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LocationRef.of("m#", "o")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LocationRef.of("m", "o".repeat(254))).isInstanceOf(IllegalArgumentException.class);
        assertThat(LocationRef.of("m", "o".repeat(253)).target()).hasSize(255);
    }

    @Test
    @DisplayName("an object keeps one payload per type, and its codec writes payloads only when there are some")
    void objectPayloads() {
        final MapObject plain = MapObject.rectangle(1, "00001", 0, 0, 8, 8);
        final ContributedPayload payload = new ContributedPayload(SPOT, new DataVersion(2),
                JsonNodeFactory.instance.objectNode().put("character", "Bram"));
        final MapObject carried = plain.withPayloads(List.of(payload));

        assertThat(MapObject.CODEC.encodeStart(JsonNodeOps.INSTANCE, plain).result().orElseThrow().has("payloads"))
                .isFalse();
        final JsonNode encoded = MapObject.CODEC.encodeStart(JsonNodeOps.INSTANCE, carried).result().orElseThrow();
        assertThat(encoded.get("payloads").toString()).isEqualTo("[{\"$payload\":\"acme.npc:spot\",\"version\":2,"
                + "\"data\":{\"character\":\"Bram\"}}]");
        assertThat(MapObject.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(carried);
        assertThat(carried.payload(SPOT)).contains(payload);
        assertThat(plain.payload(SPOT)).isEmpty();
        assertThatThrownBy(() -> plain.withPayloads(List.of(payload, payload)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a tile keeps payloads too, and a tile without any is stored as before")
    void tilePayloads() throws Exception {
        final Tile plain = new Tile(3, "", 1.0, Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                List.of(), Optional.empty(), Optional.empty());
        final ContributedPayload mask = new ContributedPayload(PayloadType.of(ModuleId.of("acme.engine"), "mask"),
                new DataVersion(1), JsonNodeFactory.instance.stringNode("ffff"));

        assertThat(Tile.CODEC.encodeStart(JsonNodeOps.INSTANCE, plain).result().orElseThrow().toString())
                .isEqualTo("{\"id\":3,\"type\":\"\",\"probability\":1.0,\"properties\":[],\"animation\":[]}");
        final Tile carried = plain.withPayloads(List.of(mask));
        final JsonNode encoded = Tile.CODEC.encodeStart(JsonNodeOps.INSTANCE, carried).result().orElseThrow();
        assertThat(Tile.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(carried);
        assertThat(Tile.CODEC.parse(JsonNodeOps.INSTANCE, JSON.readTree("{\"id\":3,\"type\":\"\","
                + "\"probability\":1.0,\"properties\":[],\"animation\":[]}")).result()).contains(plain);
        assertThat(carried.payload(mask.type())).contains(mask);
    }

    @Test
    @DisplayName("problems name their place, refuse a malformed code and an object without its layer")
    void problems() {
        final MapProblem problem = MapProblem.of(MapProblem.Severity.WARNING, "missing-lamp",
                LocalizedText.of("A lantern needs a lamp"));

        assertThat(problem.source()).isEqualTo("core.map");
        assertThat(problem.onObject("layer-1", "obj-1").atCell(new CellPoint(3, 4)).from("acme.engine"))
                .satisfies(placed -> {
                    assertThat(placed.layer()).contains("layer-1");
                    assertThat(placed.object()).contains("obj-1");
                    assertThat(placed.cell()).contains(new CellPoint(3, 4));
                    assertThat(placed.source()).isEqualTo("acme.engine");
                });
        assertThat(problem.onObject("l", "o").onLayer("l2").object()).isEmpty();
        assertThatThrownBy(() -> MapProblem.of(MapProblem.Severity.INFO, "Bad Code", LocalizedText.of("x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MapProblem(MapProblem.Severity.INFO, "a", LocalizedText.of("x"),
                Optional.empty(), Optional.of("o"), Optional.empty(), "core.map"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("cell rectangles, walkers, queries, routes and walkability keep their rules")
    void values() {
        final CellRect rect = new CellRect(-2, 3, 4, 5);
        assertThat(rect.cells()).isEqualTo(20);
        assertThat(rect.contains(-2, 3)).isTrue();
        assertThat(rect.contains(2, 3)).isFalse();
        assertThat(rect.toString()).isEqualTo("-2,3 4x5");
        assertThatThrownBy(() -> new CellRect(0, 0, 0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CellRect(Integer.MAX_VALUE, 0, 2, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Walker(" ", true)).isInstanceOf(IllegalArgumentException.class);
        assertThat(LocationQuery.all().limit()).isEqualTo(100);
        assertThatThrownBy(() -> LocationQuery.all().limitedTo(1001)).isInstanceOf(IllegalArgumentException.class);
        assertThat(LocationQuery.all().limitedTo(1000).limit()).isEqualTo(1000);
        assertThat(LocationQuery.all().named(" Ba ").matchesName("Bakery")).isTrue();
        assertThatThrownBy(() -> new Route(List.of(), 0)).isInstanceOf(IllegalArgumentException.class);
        final java.util.BitSet bits = new java.util.BitSet();
        bits.set(1);
        bits.set(40);
        final Walkability walkability = new Walkability(new CellRect(0, 0, 2, 2), bits);
        assertThat(walkability.blockedCount()).isEqualTo(1);
        assertThat(walkability.blocked(1, 0)).isTrue();
        assertThat(walkability.blocked(0, 0)).isFalse();
        assertThat(walkability.blocked(5, 5)).isTrue();
    }
}
