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
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.module.api.format.AssetInfo;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatFixture;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.AssetRef;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The round trip of the committed corpus: a part of Starely's map with the features it uses, and files written for
 * the features it does not use, every one read and written again byte for byte.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CorpusTest {

    /**
     * The corpus's root in the test resources.
     */
    @NotNull
    private static final Path ROOT = root();

    /**
     * Lists the corpus's files.
     *
     * @return the paths below the root, sorted
     */
    @NotNull
    static Stream<String> files() {
        try (Stream<Path> walk = Files.walk(ROOT)) {
            return walk.filter(Files::isRegularFile).map(file -> ROOT.relativize(file).toString().replace('\\', '/'))
                    .sorted(Comparator.naturalOrder()).toList().stream();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @ParameterizedTest
    @MethodSource("files")
    @DisplayName("a file of the corpus comes back byte for byte without a view of the project")
    void roundTripsAlone(@NotNull final String path) throws IOException {
        assertThat(check(path, FormatContext.empty())).isNull();
    }

    @ParameterizedTest
    @MethodSource("files")
    @DisplayName("a file of the corpus comes back byte for byte with its documents and images in the project")
    void roundTripsWithItsProject(@NotNull final String path) throws IOException {
        assertThat(check(path, fixture(path).context())).isNull();
    }

    @Test
    @DisplayName("the features Starely does not use are read into the model")
    void readsEveryFeature() throws IOException {
        final TileMap map = read(new TmxFormat(Target.CURRENT), TileMap.empty(), "features/isometric.tmx",
                fixture("features/isometric.tmx").context());
        assertThat(map.head().orientation()).isEqualTo("isometric");
        assertThat(map.head().className()).isEqualTo("Dungeon");
        assertThat(map.head().properties()).extracting(Property::type)
                .containsExactly("class", "int", "string", "file", "list", "color", "string", "object");
        assertThat(map.head().properties().get(0).members()).hasSize(2);
        assertThat(map.head().properties().get(3).document()).isPresent();
        assertThat(map.head().properties().get(4).items()).hasSize(3);
        assertThat(map.head().properties().get(6).value()).isEqualTo("first line\nsecond line");
        final Layer group = map.head().layers().get(0);
        assertThat(group.kind()).isEqualTo(LayerKind.GROUP);
        assertThat(group.tintColor()).contains("#ffc0c0c0");
        assertThat(group.parallaxY()).isEqualTo(0.75);
        assertThat(group.layers()).extracting(Layer::kind).containsExactly(LayerKind.TILES, LayerKind.IMAGE);
        assertThat(group.layers().get(1).image().orElseThrow().file()).isPresent();
        assertThat(map.tilesOf(group.layers().get(0).id()).orElseThrow().get(3, 3)).isEqualTo(1 | 0x8000_0000);
        final List<MapObject> objects = map.objectsOf(map.head().layers().get(1).id()).orElseThrow().objects()
                .values().stream().sorted(Comparator.comparing(MapObject::order)).toList();
        assertThat(objects).extracting(MapObject::shape).containsExactly(ObjectShape.RECTANGLE, ObjectShape.ELLIPSE,
                ObjectShape.POINT, ObjectShape.POLYGON, ObjectShape.POLYLINE, ObjectShape.TEXT, ObjectShape.CAPSULE,
                ObjectShape.RECTANGLE, ObjectShape.RECTANGLE, ObjectShape.RECTANGLE);
        assertThat(objects.get(5).text().orElseThrow().text()).isEqualTo("Hello & welcome\nto the cave");
        assertThat(objects.get(7).gid()).isEqualTo(0xC000_0002L);
        assertThat(objects.get(8).template()).contains("../starely/chest.tx");
        assertThat(map.head().tilesets().get(0).embedded().orElseThrow().wangSets().get(0).colors()).hasSize(2);
        assertThat(map.head().tilesets().get(0).embedded().orElseThrow().tiles().get(0).animation()).hasSize(2);
    }

    @Test
    @DisplayName("an infinite map keeps its chunks, and cells painted outside them go out in the map's chunk size")
    void writesNewCellsOfAnInfiniteMap() throws IOException {
        final TileMap map = read(new TmxFormat(Target.CURRENT), TileMap.empty(), "features/infinite.tmx",
                FormatContext.empty());
        final Layer csv = map.head().layers().get(0);
        assertThat(map.tilesOf(csv.id()).orElseThrow().get(-4, -4)).isEqualTo(1);
        map.tilesOf(csv.id()).orElseThrow().set(9, 9, 7);

        final String written = new String(Objects.requireNonNull(new TmxFormat(Target.CURRENT).write(map)
                .bytes(TmxFormat.FILE)), StandardCharsets.UTF_8);

        assertThat(written).contains("<chunk x=\"8\" y=\"8\" width=\"4\" height=\"4\">\n0,0,0,0,\n0,7,0,0,");
    }

    @Test
    @DisplayName("a project's types and a world's patterns are read into the model")
    void readsTypesAndPatterns() throws IOException {
        final ProjectTypes types = read(new ProjectFormat(), ProjectTypes.empty(), "features/types.tiled-project",
                FormatContext.empty());
        assertThat(types.types()).hasSize(4);
        assertThat(types.type("Spawn").orElseThrow().members()).hasSize(2);
        assertThat(types.type("Mood").orElseThrow().valuesAsFlags()).contains(Boolean.TRUE);
        assertThat(types.unknown()).extracting(member -> member.name()).contains("folders", "compatibilityVersion");
        final World world = read(new WorldFormat(), World.empty(), "features/patterns.world", FormatContext.empty());
        assertThat(world.patterns()).hasSize(1);
        assertThat(world.maps().get(0).y()).isEqualTo(128.5);
    }

    @Test
    @DisplayName("writing for Tiled 1.8 drops classes, and writing for 1.9 names the class of objects class")
    void writesForOlderTiled() throws IOException {
        final TileMap map = read(new TmxFormat(Target.CURRENT), TileMap.empty(), "features/classes-1.9.tmx",
                FormatContext.empty());
        final String nine = text(new TmxFormat(Target.V1_9).write(map));
        final String eight = text(new TmxFormat(Target.V1_8).write(map));
        final TileMap newer = read(new TmxFormat(Target.CURRENT), TileMap.empty(), "features/isometric.tmx",
                FormatContext.empty());

        assertThat(nine).contains("version=\"1.9\"", "class=\"Overworld\"", "<object id=\"1\" name=\"hero\" "
                + "class=\"Player\"");
        assertThat(eight).contains("version=\"1.8\"").doesNotContain("Overworld", "class=\"Ground\"")
                .contains("<object id=\"1\" name=\"hero\" type=\"Player\"");
        assertThat(text(new TmxFormat(Target.V1_9).write(newer))).contains("<object id=\"1\" name=\"door\" "
                + "class=\"Door\"");
    }

    @Test
    @DisplayName("numbers of eight digits come back, edited ones are written as edited, and Tiled's defaults written "
            + "by the file stay where they were")
    void keepsPrecisionAndDefaults() throws IOException {
        final TileMap map = read(new TmxFormat(Target.CURRENT), TileMap.empty(), "features/precision.tmx",
                FormatContext.empty());
        final ObjectSet<MapObject> objects = map.objects().values().iterator().next();
        objects.objects().forEach((id, object) -> {
            if (object.tmxId() == 1) {
                objects.put(id, new MapObject(5286.7985, object.y(), object.tmxId(), object.order(), object.name(),
                        object.type(), object.shape(), object.width(), object.height(), object.rotation(),
                        object.gid(), object.visible(), object.opacity(), object.template(), object.points(),
                        object.text(), object.properties(), object.form()));
            }
        });

        final String current = text(new TmxFormat(Target.CURRENT).write(map));
        assertThat(current).contains("x=\"5286.7985\" y=\"166.7984\"", "x=\"772.1747\" y=\"94.0\" "
                + "width=\"12.25\" height=\"0.30\"", "x=\"100.123456\" y=\"1000000\"", "visible=\"1\"",
                "opacity=\"0.50\"");
        assertThat(text(new TmxFormat(Target.V1_8).write(map))).contains("<layer id=\"1\" name=\"Tagged\" "
                + "width=\"2\" height=\"1\" locked=\"0\" tool=\"acme\">");
    }

    @Test
    @DisplayName("an edited embedded tileset writes its change and keeps everything else as it was")
    void editsAnEmbeddedTileset() throws IOException {
        final TileMap map = read(new TmxFormat(Target.CURRENT), TileMap.empty(), "features/isometric.tmx",
                FormatContext.empty());
        final TilesetUse use = map.head().tilesets().get(0);
        final Tileset tileset = use.embedded().orElseThrow();
        final Tile tile = tileset.tiles().get(0);
        final List<Property> properties = new ArrayList<>(tile.properties());
        properties.add(Property.of("depth", "int", "3"));
        final Tile changed = new Tile(tile.id(), tile.type(), 0.25, tile.rect(), properties, tile.image(),
                tile.collision(), tile.animation(), tile.form(), tile.animationForm());
        final Tileset edited = new Tileset(tileset.version(), tileset.tiledVersion(), tileset.name(),
                tileset.className(), tileset.tileWidth(), tileset.tileHeight(), tileset.spacing(), tileset.margin(),
                tileset.tileCount(), tileset.columns(), tileset.objectAlignment(), tileset.tileRenderSize(),
                tileset.fillMode(), tileset.backgroundColor(), tileset.image(), tileset.tileOffset(), tileset.grid(),
                tileset.properties(), tileset.wangSets(), tileset.transformations(), List.of(changed),
                tileset.form(), tileset.file());
        final TileMap after = new TileMap(CorpusSupport.withTilesets(map.head(), List.of(new TilesetUse(
                use.firstGid(), use.source(), use.tileset(), Optional.of(edited), use.tileCount(), use.form()))),
                map.tiles(), map.objects(), map.data());

        final String original = new String(Files.readAllBytes(ROOT.resolve("features/isometric.tmx")),
                StandardCharsets.UTF_8);
        assertThat(text(new TmxFormat(Target.CURRENT).write(after))).isEqualTo(original
                .replace("<tile id=\"0\" type=\"floor\" probability=\"0.5\">",
                        "<tile id=\"0\" type=\"floor\" probability=\"0.25\">")
                .replace("""
                            <property name="walkable" type="bool" value="true"/>
                        """, """
                            <property name="walkable" type="bool" value="true"/>
                            <property name="depth" type="int" value="3"/>
                        """));
    }

    @Test
    @DisplayName("an edited gzip chunk of an infinite map is written anew, and the other chunks keep their text")
    void editsAGzipChunk() throws IOException {
        final TileMap map = read(new TmxFormat(Target.CURRENT), TileMap.empty(), "features/infinite-gzip.tmx",
                FormatContext.empty());
        final Layer gzip = map.head().layers().get(0);
        map.tilesOf(gzip.id()).orElseThrow().set(1, 1, 4);

        final String written = text(new TmxFormat(Target.CURRENT).write(map));
        final TileMap again = new TmxFormat(Target.CURRENT).readNew(FileSet.builder().add(TmxFormat.FILE,
                written.getBytes(StandardCharsets.UTF_8)).build(), TileMap.empty()).result().orElseThrow();

        assertThat(again.tilesOf(again.head().layers().get(0).id()).orElseThrow().get(1, 1)).isEqualTo(4);
        assertThat(again.tilesOf(again.head().layers().get(0).id()).orElseThrow().get(3, 3))
                .isEqualTo(3 | 0x4000_0000);
        final String original = new String(Files.readAllBytes(ROOT.resolve("features/infinite-gzip.tmx")),
                StandardCharsets.UTF_8);
        final String first = original.substring(original.indexOf("<chunk x=\"-4\""),
                original.indexOf("</chunk>") + 8);
        assertThat(written).contains(first);
    }

    /**
     * Reads and writes one file of the corpus.
     *
     * @param path    the file's path below the corpus's root
     * @param context the context
     * @return {@code null} if it comes back byte for byte, else the difference
     * @throws IOException if the file cannot be read
     */
    @Nullable
    private static String check(@NotNull final String path, @NotNull final FormatContext context) throws IOException {
        final byte[] bytes = Files.readAllBytes(ROOT.resolve(path));
        if (path.endsWith(".tmx")) {
            return RoundTrip.check(new TmxFormat(Target.CURRENT), TileMap.empty(), bytes, context);
        }
        if (path.endsWith(".tsx")) {
            return RoundTrip.check(new TsxFormat(Target.CURRENT), Tileset.empty(), bytes, context);
        }
        if (path.endsWith(".world")) {
            return RoundTrip.check(new WorldFormat(), World.empty(), bytes, context);
        }
        return RoundTrip.check(new ProjectFormat(), ProjectTypes.empty(), bytes, context);
    }

    /**
     * Reads one file of the corpus.
     *
     * @param <T>     the content type
     * @param format  the format
     * @param initial the content of a new document
     * @param path    the file's path below the corpus's root
     * @param context the context
     * @return the content
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static <T> T read(@NotNull final DocumentFormat<T> format,
                              @NotNull final T initial,
                              @NotNull final String path,
                              @NotNull final FormatContext context) throws IOException {
        final String at = format.shape().path().orElseThrow();
        return format.readNew(FileSet.builder().add(at, Files.readAllBytes(ROOT.resolve(path))).build(), initial,
                context).result().orElseThrow();
    }

    /**
     * Returns the text of a format's one file.
     *
     * @param files the files
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final FileSet files) {
        return new String(Objects.requireNonNull(files.bytes(files.paths().get(0))), StandardCharsets.UTF_8);
    }

    /**
     * Returns a project that holds every file of the corpus as a document, and the images of the features corpus.
     *
     * @param path the path of the file read or written
     * @return the fixture, with the file's folder as the format's place
     */
    @NotNull
    private static FormatFixture fixture(@NotNull final String path) {
        final FormatFixture.Builder builder = FormatFixture.in(ProjectPaths.parent(path));
        files().forEach(file -> builder.document(UUID.nameUUIDFromBytes(file.getBytes(StandardCharsets.UTF_8))
                .toString(), file));
        for (final String image : List.of("starely/dungeon.png", "starely/sky.png", "starely/barrels.png",
                "starely/one.png")) {
            builder.file(AssetRef.of(UUID.nameUUIDFromBytes(image.getBytes(StandardCharsets.UTF_8))), image,
                    AssetInfo.file(image.substring(image.lastIndexOf('/') + 1), "image/png", 64));
        }
        return builder.build();
    }

    /**
     * Finds the corpus's root.
     *
     * @return the directory
     */
    @NotNull
    private static Path root() {
        try {
            return Path.of(Objects.requireNonNull(CorpusTest.class.getResource("/corpus"), "the corpus").toURI());
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
