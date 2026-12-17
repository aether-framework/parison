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

package de.splatgames.parison.map.tiled;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@code object} properties: Tiled ids become the stable ids of their targets on reading, and the targets'
 * current Tiled ids on writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ObjectRefsTest {

    /**
     * A map whose properties point at objects of the same and of a later layer, from the map, a layer, an object and a
     * class member, and at objects the map does not hold.
     */
    @NotNull
    private static final String MAP = """
            <?xml version="1.0" encoding="UTF-8"?>
            <map version="1.10" tiledversion="1.11.2" orientation="orthogonal" renderorder="right-down" width="4" \
            height="4" tilewidth="16" tileheight="16" infinite="0" nextlayerid="3" nextobjectid="4">
             <properties>
              <property name="start" type="object" value="3"/>
             </properties>
             <objectgroup id="1" name="Lights">
              <properties>
               <property name="main" type="object" value="1"/>
              </properties>
              <object id="1" name="Lamp" x="16" y="16">
               <properties>
                <property name="sprite" type="object" value="3"/>
                <property name="gone" type="object" value="99"/>
                <property name="none" type="object" value="0"/>
                <property name="wiring" type="class" propertytype="Wiring">
                 <properties>
                  <property name="switch" type="object" value="2"/>
                 </properties>
                </property>
               </properties>
               <point/>
              </object>
              <object id="2" name="Switch" x="32" y="16">
               <point/>
              </object>
             </objectgroup>
             <objectgroup id="2" name="Sprites">
              <object id="3" name="Lantern" x="48" y="48" width="16" height="16"/>
             </objectgroup>
            </map>
            """;

    @Test
    @DisplayName("reading a map turns Tiled ids into stable ids, also for targets on later layers and in class members")
    void resolvesOnRead() {
        final TileMap map = read(MAP);
        final String lamp = idOf(map, "Lamp");
        final String lantern = idOf(map, "Lantern");
        final String light = idOf(map, "Switch");
        final MapObject read = object(map, lamp);

        assertThat(property(read, "sprite").object()).contains(lantern);
        assertThat(property(read, "sprite").value()).isEqualTo("3");
        assertThat(property(read, "wiring").members().getFirst().object()).contains(light);
        assertThat(property(read, "gone").object()).isEmpty();
        assertThat(property(read, "gone").value()).isEqualTo("99");
        assertThat(property(read, "none").object()).isEmpty();
        assertThat(map.head().properties().getFirst().object()).contains(lantern);
        final Layer lights = map.head().layers().getFirst();
        assertThat(lights.properties().getFirst().object()).contains(lamp);
    }

    @Test
    @DisplayName("an unchanged map is written back byte for byte")
    void roundTrip() {
        assertThat(RoundTrip.check(new TmxFormat(Target.CURRENT), TileMap.empty(), MAP.getBytes(StandardCharsets.UTF_8),
                FormatContext.empty())).isNull();
    }

    @Test
    @DisplayName("writing a map writes the target's current Tiled id, and the kept text for a target that is gone")
    void writesCurrentIds() {
        final TileMap map = read(MAP);
        final String lantern = idOf(map, "Lantern");
        final String light = idOf(map, "Switch");
        final ObjectSet<MapObject> sprites = setOf(map, lantern);
        sprites.put(lantern, object(map, lantern).withTmxId(42));
        setOf(map, light).remove(light);

        final String written = write(map);

        assertThat(written).contains("<property name=\"start\" type=\"object\" value=\"42\"/>")
                .contains("<property name=\"sprite\" type=\"object\" value=\"42\"/>")
                .contains("<property name=\"gone\" type=\"object\" value=\"99\"/>")
                .contains("<property name=\"switch\" type=\"object\" value=\"2\"/>")
                .contains("<property name=\"main\" type=\"object\" value=\"1\"/>");
    }

    @Test
    @DisplayName("a property picked in the editor writes its target's Tiled id, whatever text it carries")
    void writesPickedTargets() {
        final TileMap map = read(MAP);
        final String lamp = idOf(map, "Lamp");
        final String light = idOf(map, "Switch");
        final MapObject before = object(map, lamp);
        final MapObject changed = new MapObject(before.x(), before.y(), before.tmxId(), before.order(), before.name(),
                before.type(), before.shape(), before.width(), before.height(), before.rotation(), before.gid(),
                before.visible(), before.opacity(), before.template(), before.points(), before.text(),
                List.of(Property.pointingAt("sprite", light, 0)), before.form());
        setOf(map, lamp).put(lamp, changed);

        assertThat(write(map)).contains("<property name=\"sprite\" type=\"object\" value=\"2\"/>");
    }

    @Test
    @DisplayName("the stored form of a resolved property keeps both the Tiled id and the stable id")
    void storedForm() {
        final TileMap map = read(MAP);
        final Property sprite = property(object(map, idOf(map, "Lamp")), "sprite");

        assertThat(sprite).isEqualTo(Property.pointingAt("sprite", idOf(map, "Lantern"), 3));
        assertThat(ObjectRefs.written(sprite, Map.of())).isEqualTo("3");
        assertThat(ObjectRefs.written(sprite.withValue("03"), Map.of(idOf(map, "Lantern"), 3))).isEqualTo("03");
        assertThat(ObjectRefs.written(Property.of("plain", "int", "3"), Map.of())).isEqualTo("3");
        assertThat(sprite.withObject(Optional.empty()).object()).isEmpty();
    }

    /**
     * Reads a TMX text.
     *
     * @param text the file
     * @return the map
     */
    @NotNull
    private static TileMap read(@NotNull final String text) {
        return new TmxFormat(Target.CURRENT).readNew(FileSet.builder().add(TmxFormat.FILE,
                text.getBytes(StandardCharsets.UTF_8)).build(), TileMap.empty()).result().orElseThrow();
    }

    /**
     * Writes a map as TMX text.
     *
     * @param map the map
     * @return the file as text
     */
    @NotNull
    private static String write(@NotNull final TileMap map) {
        return new String(Objects.requireNonNull(new TmxFormat(Target.CURRENT).write(map).bytes(TmxFormat.FILE)),
                StandardCharsets.UTF_8);
    }

    /**
     * Returns the stable id of the object with a name.
     *
     * @param map  the map
     * @param name the object's name
     * @return the stable id
     */
    @NotNull
    private static String idOf(@NotNull final TileMap map, @NotNull final String name) {
        return map.objects().values().stream().flatMap(set -> set.objects().entrySet().stream())
                .filter(entry -> entry.getValue().name().equals(name)).map(Map.Entry::getKey).findFirst()
                .orElseThrow();
    }

    /**
     * Returns the set that holds an object.
     *
     * @param map the map
     * @param id  the object's stable id
     * @return the set
     */
    @NotNull
    private static ObjectSet<MapObject> setOf(@NotNull final TileMap map, @NotNull final String id) {
        return map.objects().values().stream().filter(set -> set.find(id).isPresent()).findFirst().orElseThrow();
    }

    /**
     * Returns an object.
     *
     * @param map the map
     * @param id  the object's stable id
     * @return the object
     */
    @NotNull
    private static MapObject object(@NotNull final TileMap map, @NotNull final String id) {
        return setOf(map, id).find(id).orElseThrow();
    }

    /**
     * Returns an object's property by name.
     *
     * @param object the object
     * @param name   the property's name
     * @return the property
     */
    @NotNull
    private static Property property(@NotNull final MapObject object, @NotNull final String name) {
        return object.properties().stream().filter(each -> each.name().equals(name)).findFirst().orElseThrow();
    }
}
