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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapSummary;
import de.splatgames.parison.map.api.extension.MapCheck;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TmxFormat;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of the service {@link MapApi#MAPS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapsServiceTest {

    @Test
    @DisplayName("the maps the person sees are listed by name, each with its grid and layers")
    void listsMaps() {
        final MapsService service = new MapsService(call(List.of(document("m2", "Village", 64),
                document("m1", "Harbor", 32))));

        assertThat(service.maps()).extracting(MapSummary::name).containsExactly("Harbor", "Village");
        final MapSummary harbor = service.map("m1").orElseThrow();
        assertThat(harbor.width()).isEqualTo(32);
        assertThat(harbor.orientation()).isEqualTo("orthogonal");
        assertThat(harbor.layers()).extracting(MapSummary.LayerSummary::kind).containsExactly(LayerKind.TILES);
        assertThat(service.toString()).isEqualTo("Maps[project p1 for acme.npcs]");
    }

    @Test
    @DisplayName("a map the person does not see is answered as one that does not exist")
    void hidesWhatThePersonDoesNotSee() {
        final MapsService service = new MapsService(call(List.of()));

        assertThat(service.maps()).isEmpty();
        assertThat(service.map("m1")).isEmpty();
        assertThatThrownBy(() -> service.map(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a check finds a tileset by a path's file name, preferring one the map uses, else only a unique one")
    void findsTilesetsByPath() {
        final ProjectDocument<TileMap> plain = document("m1", "Harbor", 4);
        final MapHead head = plain.content().head();
        final MapHead using = new MapHead(head.version(), head.tiledVersion(), head.className(), head.orientation(),
                head.renderOrder(), head.compressionLevel(), head.width(), head.height(), head.tileWidth(),
                head.tileHeight(), head.hexSideLength(), head.staggerAxis(), head.staggerIndex(),
                head.parallaxOriginX(), head.parallaxOriginY(), head.backgroundColor(), head.infinite(),
                head.nextLayerId(), head.nextObjectId(), head.properties(), head.editorSettings(),
                List.of(new TilesetUse(1, "birds.tsx", Optional.of(DocumentRef.of("t2")), Optional.empty(), 4,
                        Optional.empty())), head.layers(), head.variants(), head.form(), head.file());
        final Tileset birds = Tileset.empty();
        final Tileset other = new Tileset(birds.version(), birds.tiledVersion(), "other", "", 8, 8, 0, 0, 0, 0,
                birds.objectAlignment(), birds.tileRenderSize(), birds.fillMode(), birds.backgroundColor(),
                birds.image(), birds.tileOffset(), birds.grid(), birds.properties(), birds.wangSets(),
                birds.transformations(), birds.tiles(), birds.form(), birds.file());
        final List<Optional<Tileset>> found = new java.util.ArrayList<>();
        final MapCheck check = context -> {
            found.add(context.tilesetAt("critters/birds.tsx"));
            found.add(context.tilesetAt("gulls.tsx"));
            found.add(context.tilesetAt("missing.tsx"));
            return List.of();
        };
        final ServiceCall call = ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("acme.npcs")),
                ProjectDocuments.of(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "Harbor", TileMap.of(using)),
                        new ProjectDocument<>(MapApi.TILESET, "t1", "birds", birds),
                        new ProjectDocument<>(MapApi.TILESET, "t2", "birds", other),
                        new ProjectDocument<>(MapApi.TILESET, "t3", "gulls", other))),
                Extensions.from(List.of(Contributed.of(MapApi.CHECKS, ModuleId.of("acme.npcs"), check))));

        new MapsService(call).problems("m1");

        assertThat(found).containsExactly(Optional.of(other), Optional.of(other), Optional.empty());
    }

    @Test
    @DisplayName("a map's TMX file is the bytes the format tmx writes without a view of the project")
    void writesTmx() {
        final TileMap map = document("m1", "Harbor", 4).content();
        final MapsService service = new MapsService(call(List.of()));

        assertThat(service.tmx(map)).hasValueSatisfying(bytes -> assertThat(bytes).isEqualTo(
                new TmxFormat(Target.CURRENT).write(map).bytes(TmxFormat.FILE)));
        assertThat(new String(service.tmx(map).orElseThrow(), java.nio.charset.StandardCharsets.UTF_8))
                .startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<map version=\"1.10\"");
        assertThatThrownBy(() -> service.tmx(null)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Returns a call that shows documents.
     *
     * @param documents the documents the person sees
     * @return the call
     */
    @NotNull
    private static ServiceCall call(@NotNull final List<ProjectDocument<TileMap>> documents) {
        return ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("acme.npcs")),
                ProjectDocuments.of(documents));
    }

    /**
     * Returns a map document with one tile layer.
     *
     * @param id    the document's id
     * @param name  the document's name
     * @param width the map's columns
     * @return the document
     */
    @NotNull
    private static ProjectDocument<TileMap> document(@NotNull final String id,
                                                     @NotNull final String name,
                                                     final int width) {
        final MapHead head = new MapHead(Optional.of("1.10"), Optional.empty(), "", "orthogonal",
                Optional.of("right-down"), -1, width, 16, 16, 16, 0, Optional.empty(), Optional.empty(), 0.0, 0.0,
                Optional.empty(), false, 2, 1, List.of(), Optional.empty(), List.of(),
                List.of(Layer.of("ground-" + id, 1, LayerKind.TILES, "Ground")), List.of(), Optional.empty(),
                FileForm.XML);
        return new ProjectDocument<>(MapApi.MAP, id, name, TileMap.of(head));
    }
}
