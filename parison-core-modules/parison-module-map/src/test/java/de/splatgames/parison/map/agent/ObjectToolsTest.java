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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.agent.ObjectWriting.AddObjects;
import de.splatgames.parison.map.api.agent.ObjectWriting.ChangeObjects;
import de.splatgames.parison.map.api.agent.ObjectWriting.NewObject;
import de.splatgames.parison.map.api.agent.ObjectWriting.NewShape;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsAdded;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsChanged;
import de.splatgames.parison.map.api.agent.ObjectWriting.ObjectsRemoved;
import de.splatgames.parison.map.api.agent.ObjectWriting.PropertyValue;
import de.splatgames.parison.map.api.agent.ObjectWriting.RemoveObjects;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests the object tools: what they add, change and remove, and every way a call is refused whole.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ObjectToolsTest {

    /**
     * The module under test.
     */
    private static final ModuleTester MAPS = ModuleTester.of(MapModule.class);

    /**
     * The village's reference.
     */
    private static final DocumentRef VILLAGE = DocumentRef.of(MapFixtures.VILLAGE);

    @Test
    @DisplayName("adds objects after the layer's others, numbered by the map, with new stable ids")
    void adds() {
        final ToolRunResult<ObjectsAdded> result = add(List.of(
                new NewObject("Well", Optional.of("landmark"), NewShape.ELLIPSE, 48, 64, Optional.of(16.0),
                        Optional.of(16.0), Optional.empty(), Optional.empty(), List.of()),
                new NewObject("Flower", Optional.empty(), NewShape.RECTANGLE, 80, 64, Optional.of(16.0),
                        Optional.of(16.0), Optional.empty(), Optional.of(6L), List.of(new PropertyValue("scent",
                        Optional.empty(), "sweet")))));

        final List<ObjectsAdded.Added> added = result.requireOutput().added();
        assertThat(added).extracting(ObjectsAdded.Added::name).containsExactly("Well", "Flower");
        assertThat(added).allSatisfy(object -> assertThat(StableIds.isValid(object.id())).isTrue());
        final ObjectSet<MapObject> objects = layer(result.applied().assertStored().document(MapApi.MAP, VILLAGE));
        final MapObject well = objects.find(added.get(0).id()).orElseThrow();
        final MapObject flower = objects.find(added.get(1).id()).orElseThrow();
        assertThat(well.tmxId()).isEqualTo(3);
        assertThat(flower.tmxId()).isEqualTo(4);
        assertThat(well.shape()).isEqualTo(ObjectShape.ELLIPSE);
        assertThat(well.order()).isGreaterThan("00001");
        assertThat(flower.order()).isGreaterThan(well.order());
        assertThat(flower.gid()).isEqualTo(6);
        assertThat(flower.properties()).extracting(Property::name, Property::type, Property::value)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("scent", "string", "sweet"));
        assertThat(objects.size()).isEqualTo(4);
    }

    @Test
    @DisplayName("refuses tiles of no tileset, sized points, wrong layers and bad property values")
    void refusesBadObjects() {
        assertThat(add(List.of(object(NewShape.RECTANGLE, Optional.empty(), Optional.of(99L), List.of())))
                .failure()).startsWith("The gid 99 shows no tile");
        assertThat(add(List.of(object(NewShape.ELLIPSE, Optional.empty(), Optional.of(3L), List.of()))).failure())
                .isEqualTo("A tile object is a RECTANGLE; \"Stone\" is shaped ELLIPSE");
        assertThat(add(List.of(object(NewShape.POINT, Optional.of(4.0), Optional.empty(), List.of()))).failure())
                .isEqualTo("A point has no size; leave out width and height of \"Stone\"");
        assertThat(add(List.of(object(NewShape.POINT, Optional.empty(), Optional.empty(), List.of(
                new PropertyValue("weight", Optional.of("int"), "heavy"))))).failure())
                .isEqualTo("The property weight is of type int; \"heavy\" is no int value");
        assertThat(add(List.of(object(NewShape.POINT, Optional.empty(), Optional.empty(), List.of(
                new PropertyValue("door", Optional.of("object"), "3"))))).failure())
                .startsWith("The property door is of type object; agents set only");
        assertThat(MAPS.tool(MapAgent.OBJECTS_ADD).documents(MapFixtures.village())
                .call(new AddObjects(MapFixtures.VILLAGE, "ground", List.of(object(NewShape.POINT, Optional.empty(),
                        Optional.empty(), List.of())))).failure())
                .startsWith("The layer ground (\"Ground\") is a tile layer");
        assertThat(add(List.of()).failure()).isEqualTo("The call names no objects to add");
    }

    @Test
    @DisplayName("a change proposes only the fields that differ, with what they held as its base")
    void changes() {
        final MapObject bush = bush(MapFixtures.village());
        final ToolRunResult<ObjectsChanged> result = change(MapFixtures.village(), new ChangeObjects.Change(
                "objects", MapFixtures.BUSH, ObjectViews.fingerprint(bush), Optional.of("Rosebush"),
                Optional.empty(), Optional.empty(), Optional.of(40.0), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(false), List.of(new PropertyValue("height", Optional.empty(), "3"))));

        assertThat(result.requireOutput()).isEqualTo(new ObjectsChanged(1, 0));
        final Edit.ObjectEdit edit = (Edit.ObjectEdit) result.edits().getFirst();
        assertThat(edit.action()).isEqualTo(Edit.ObjectAction.UPDATE);
        assertThat(edit.content().propertyNames()).containsExactlyInAnyOrder("name", "y", "visible", "properties");
        assertThat(edit.base().get("name").stringValue()).isEqualTo("Bush");
        assertThat(edit.base().get("visible").isNull()).isTrue();
        final MapObject after = layer(result.applied().assertStored().document(MapApi.MAP, VILLAGE))
                .find(MapFixtures.BUSH).orElseThrow();
        assertThat(after.name()).isEqualTo("Rosebush");
        assertThat(after.y()).isEqualTo(40.0);
        assertThat(after.visible()).isFalse();
        assertThat(after.tmxId()).isEqualTo(bush.tmxId());
        assertThat(after.properties().getFirst().type()).isEqualTo("int");
        assertThat(after.properties().getFirst().value()).isEqualTo("3");
    }

    @Test
    @DisplayName("a change of the position alone travels as a move, and a change to what is there changes nothing")
    void moves() {
        final MapObject bush = bush(MapFixtures.village());
        final ToolRunResult<ObjectsChanged> moved = change(MapFixtures.village(), position(bush, 600.0, 32.0));
        final ToolRunResult<ObjectsChanged> same = change(MapFixtures.village(), position(bush, 32.0, 32.0));

        assertThat(((Edit.ObjectEdit) moved.edits().getFirst()).action()).isEqualTo(Edit.ObjectAction.MOVE);
        final JsonNode read = Objects.requireNonNull(((Edit.ObjectEdit) moved.edits().getFirst()).base());
        assertThat(read.path("x").asDouble() + "," + read.path("y").asDouble()).as("a move names both coordinates "
                + "it read, also the one that stays").isEqualTo("32.0,32.0");
        assertThat(layer(moved.applied().assertStored().document(MapApi.MAP, VILLAGE)).find(MapFixtures.BUSH)
                .orElseThrow().x()).isEqualTo(600.0);
        assertThat(same.requireOutput()).isEqualTo(new ObjectsChanged(0, 1));
        assertThat(same.edits()).isEmpty();
    }

    @Test
    @DisplayName("an object changed since it was read refuses the whole call, and nothing is stored")
    void refusesStaleObjects() {
        final ProjectDocument<TileMap> village = MapFixtures.village();
        final MapObject read = bush(village);
        final MapObject house = village.content().objectsOf("objects").orElseThrow().find(MapFixtures.HOUSE)
                .orElseThrow();
        final ProjectDocument<TileMap> moved = MapFixtures.with(village, MapFixtures.placed(village.content(),
                "objects", MapFixtures.BUSH, new MapObject(48, 32, read.tmxId(), read.order(), read.name(),
                        read.type(), read.shape(), read.width(), read.height(), read.rotation(), read.gid(),
                        read.visible(), read.opacity(), read.template(), read.points(), read.text(),
                        read.properties(), read.form())));

        final ToolRunResult<ObjectsChanged> result = MAPS.tool(MapAgent.OBJECTS_CHANGE).documents(moved)
                .call(new ChangeObjects(MapFixtures.VILLAGE, List.of(position(house, 0, 0), position(read, 1, 1))));
        final ToolRunResult<ObjectsRemoved> removal = MAPS.tool(MapAgent.OBJECTS_REMOVE).documents(moved)
                .call(new RemoveObjects(MapFixtures.VILLAGE, List.of(new RemoveObjects.Removal("objects",
                        MapFixtures.BUSH, ObjectViews.fingerprint(read)))));

        assertThat(result.failure()).isEqualTo("Objects changed since they were read, so nothing was written: "
                + MapFixtures.BUSH + ". Read them again with objects_read and decide anew");
        assertThat(result.edits()).isEmpty();
        assertThat(removal.failure()).startsWith("Objects changed since they were read");
        assertThat(removal.edits()).isEmpty();
    }

    @Test
    @DisplayName("removes objects with their whole stored form as the base; a missing or repeated one is refused")
    void removes() {
        final MapObject bush = bush(MapFixtures.village());
        final ToolRunResult<ObjectsRemoved> result = remove(List.of(new RemoveObjects.Removal("objects",
                MapFixtures.BUSH, ObjectViews.fingerprint(bush))));

        assertThat(result.requireOutput()).isEqualTo(new ObjectsRemoved(1));
        assertThat(((Edit.ObjectEdit) result.edits().getFirst()).base()).isEqualTo(ObjectViews.json(bush));
        assertThat(layer(result.applied().assertStored().document(MapApi.MAP, VILLAGE)).find(MapFixtures.BUSH))
                .isEmpty();
        assertThat(remove(List.of(new RemoveObjects.Removal("objects", "019a0000-0000-7000-8000-0000000000ff",
                "0"))).failure()).isEqualTo("The layer objects has no object 019a0000-0000-7000-8000-0000000000ff; "
                + "objects_read lists its objects");
        assertThat(remove(List.of(new RemoveObjects.Removal("objects", MapFixtures.BUSH, "x"),
                new RemoveObjects.Removal("objects", MapFixtures.BUSH, "x"))).failure())
                .isEqualTo("The object " + MapFixtures.BUSH + " is named twice; name each object once");
    }

    /**
     * Returns a change of an object's position.
     *
     * @param object the object as read
     * @param x      the new horizontal position
     * @param y      the new vertical position
     * @return the change of the bush or the house, by name
     */
    @NotNull
    static ChangeObjects.Change position(@NotNull final MapObject object, final double x, final double y) {
        return new ChangeObjects.Change("objects", object.name().equals("House") ? MapFixtures.HOUSE
                : MapFixtures.BUSH, ObjectViews.fingerprint(object), Optional.empty(), Optional.empty(),
                Optional.of(x), Optional.of(y), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                List.of());
    }

    /**
     * Returns the bush of a village.
     *
     * @param village the village
     * @return the bush
     */
    @NotNull
    static MapObject bush(@NotNull final ProjectDocument<TileMap> village) {
        return layer(village.content()).find(MapFixtures.BUSH).orElseThrow();
    }

    /**
     * Returns the objects of a village's object layer.
     *
     * @param map the map
     * @return the objects
     */
    @NotNull
    static ObjectSet<MapObject> layer(@NotNull final TileMap map) {
        return map.objectsOf("objects").orElseThrow();
    }

    /**
     * Returns a new object named Stone.
     *
     * @param shape      the shape
     * @param width      the width
     * @param gid        the tile
     * @param properties the properties
     * @return the object
     */
    @NotNull
    private static NewObject object(@NotNull final NewShape shape,
                                    @NotNull final Optional<Double> width,
                                    @NotNull final Optional<Long> gid,
                                    @NotNull final List<PropertyValue> properties) {
        return new NewObject("Stone", Optional.empty(), shape, 1, 1, width, Optional.empty(), Optional.empty(), gid,
                properties);
    }

    /**
     * Adds objects to the village's object layer.
     *
     * @param objects the objects
     * @return the result
     */
    @NotNull
    private static ToolRunResult<ObjectsAdded> add(@NotNull final List<NewObject> objects) {
        return MAPS.tool(MapAgent.OBJECTS_ADD).documents(MapFixtures.village())
                .call(new AddObjects(MapFixtures.VILLAGE, "objects", objects));
    }

    /**
     * Changes objects of a village.
     *
     * @param village the village
     * @param change  the change
     * @return the result
     */
    @NotNull
    private static ToolRunResult<ObjectsChanged> change(@NotNull final ProjectDocument<TileMap> village,
                                                        @NotNull final ChangeObjects.Change change) {
        return MAPS.tool(MapAgent.OBJECTS_CHANGE).documents(village)
                .call(new ChangeObjects(MapFixtures.VILLAGE, List.of(change)));
    }

    /**
     * Removes objects of the village.
     *
     * @param removals the objects
     * @return the result
     */
    @NotNull
    private static ToolRunResult<ObjectsRemoved> remove(@NotNull final List<RemoveObjects.Removal> removals) {
        return MAPS.tool(MapAgent.OBJECTS_REMOVE).documents(MapFixtures.village())
                .call(new RemoveObjects(MapFixtures.VILLAGE, removals));
    }
}
