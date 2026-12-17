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
package de.splatgames.parison.map.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests which role a layer has when the built-in role and contributed roles recognize it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapExtensionsTest {

    /**
     * An orthogonal map's head.
     */
    @NotNull
    private static final MapHead HEAD = MapHead.orthogonal(4, 4, 16, 16);

    @Test
    @DisplayName("a contributed role takes a name over only for the layer kinds it allows and on the maps it accepts")
    void takeoverIsLimited() {
        final MapExtensions extensions = new MapExtensions(Extensions.from(List.of(Contributed.of(
                MapApi.LAYER_ROLES, ModuleId.of("acme.engine"), LayerRole.builder("solid").names("Collision")
                        .layerKinds(LayerKind.OBJECTS).onMaps(head -> head.width() > 10).build()))));
        final MapHead large = MapHead.orthogonal(20, 20, 16, 16);
        final Layer tiles = Layer.of("layer-2", 2, LayerKind.TILES, "Collision");

        assertThat(extensions.roleOf(large, layer("Collision", ""))).contains("acme.engine:solid");
        assertThat(extensions.roleOf(HEAD, layer("Collision", ""))).contains(LayerRole.COLLISION);
        assertThat(extensions.roleOf(large, tiles)).contains(LayerRole.COLLISION);
        assertThat(extensions.roleOf(HEAD, layer("Walls", "acme.engine:solid"))).contains("acme.engine:solid");
    }

    @Test
    @DisplayName("a contributed role that knows the name takes the layer over from the built-in collision role")
    void contributedRolesWinOverTheBuiltInOne() {
        final MapExtensions extensions = new MapExtensions(Extensions.from(List.of(Contributed.of(
                MapApi.LAYER_ROLES, ModuleId.of("acme.engine"), LayerRole.builder("solid").names("Collision")
                        .build()))));

        assertThat(extensions.roleOf(HEAD, layer("Collision", ""))).contains("acme.engine:solid");
        assertThat(extensions.roleOf(HEAD, layer("collision", ""))).contains("acme.engine:solid");
    }

    @Test
    @DisplayName("the built-in role still has the layers no contributed role names, and the class wins over a name")
    void theBuiltInRoleIsTheFallback() {
        final MapExtensions none = new MapExtensions(Extensions.none());
        final MapExtensions engine = new MapExtensions(Extensions.from(List.of(Contributed.of(MapApi.LAYER_ROLES,
                ModuleId.of("acme.engine"), LayerRole.builder("solid").names("Walls").build()))));

        assertThat(none.roleOf(HEAD, layer("Collision", ""))).contains(LayerRole.COLLISION);
        assertThat(engine.roleOf(HEAD, layer("Collision", ""))).contains(LayerRole.COLLISION);
        assertThat(engine.roleOf(HEAD, layer("Walls", LayerRole.COLLISION))).contains(LayerRole.COLLISION);
        assertThat(engine.roleOf(HEAD, layer("Ground", ""))).isEmpty();
    }

    /**
     * Makes an object layer.
     *
     * @param name      the layer's name
     * @param className the layer's class
     * @return the layer
     */
    @NotNull
    private static Layer layer(@NotNull final String name, @NotNull final String className) {
        final Layer plain = Layer.of("layer-1", 1, LayerKind.OBJECTS, name);
        return new Layer(plain.id(), plain.tmxId(), plain.kind(), plain.name(), className, plain.width(),
                plain.height(), plain.visible(), plain.locked(), plain.opacity(), plain.tintColor(), plain.offsetX(),
                plain.offsetY(), plain.parallaxX(), plain.parallaxY(), plain.mode(), plain.properties(), plain.data(),
                plain.color(), plain.drawOrder(), plain.image(), plain.repeatX(), plain.repeatY(), plain.layers(),
                plain.spec(), plain.variant(), plain.form());
    }
}
