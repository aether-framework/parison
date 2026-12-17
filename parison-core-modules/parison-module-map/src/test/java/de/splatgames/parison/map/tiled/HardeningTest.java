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

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.map.tiled.json.QtJson;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.DecodeBudget;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.DocumentLinks;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatAssets;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.service.Services;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Regression tests of what the isolated review of the readers and writers found: bombs, lost edits, files that
 * import but cannot be exported, attributes that come back after they were left out, and silent losses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HardeningTest {

    /**
     * The start of every map here: a 1 by 1 orthogonal map whose layers follow.
     */
    @NotNull
    private static final String HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<map version=\"1.10\" "
            + "orientation=\"orthogonal\" width=\"1\" height=\"1\" tilewidth=\"16\" tileheight=\"16\" infinite=\"%s\" "
            + "nextlayerid=\"9\" nextobjectid=\"9\">\n";

    @Test
    @Timeout(20)
    @DisplayName("a layer whose compressed data claims more cells than a file may hold is refused before it is decoded")
    void refusesDecompressionBombs() throws IOException {
        final String bomb = layer(8192, 8192, 1);

        assertThat(readMap(finite(bomb))).hasValueSatisfying(error -> assertThat(error)
                .contains("67108864 cells, more than the 12582912 a file may hold"));
        final String quarter = layer(2048, 2048, 1);
        assertThat(readMap(finite(quarter + quarter + quarter + quarter))).hasValueSatisfying(error ->
                assertThat(error).contains("more than the 12582912 a file may hold"));
    }

    @Test
    @Timeout(20)
    @DisplayName("the documents of one import share one budget, and a file beyond it is refused before it is decoded")
    void sharesTheImportsBudget() throws IOException {
        final FormatContext context = FormatContext.of(Extensions.none(), ProjectDocuments.none(), Services.none(),
                FormatAssets.none(), DocumentLinks.none(), DecodeBudget.of(8L * 1000 * 1000 + 1000));
        final byte[] file = bytes(finite(layer(1000, 1000, 1)));

        assertThat(read(new TmxFormat(Target.CURRENT), TileMap.empty(), file, context).isSuccess()).isTrue();
        assertThat(read(new TmxFormat(Target.CURRENT), TileMap.empty(), file, context).error())
                .hasValueSatisfying(error -> assertThat(error).contains("more than the import has room for"));
    }

    @Test
    @Timeout(20)
    @DisplayName("the old tile elements of a huge layer allocate nothing ahead of the tiles the file holds")
    void countsOldTilesAsTheyAreRead() {
        final String empty = """
                <layer id="1" name="a" width="3000" height="3000">
                  <data/>
                 </layer>
                """;

        assertThat(readMap(finite(empty))).hasValueSatisfying(error -> assertThat(error)
                .contains("holds 0 tiles, but its layer has 9000000"));
        assertThat(readMap(finite("""
                <layer id="1" name="a" width="33554432" height="1">
                  <data/>
                 </layer>
                """))).hasValueSatisfying(error -> assertThat(error).contains("more than a grid holds"));
    }

    @Test
    @DisplayName("chunks outside the grid, oversized chunks and an oversized chunk size are refused, so every map read "
            + "can be written")
    void refusesWhatCannotBeWritten() {
        for (final String x : new String[] {"100000000", "-2147483648", "16777214", "2147483632"}) {
            assertThat(readMap(infinite("<chunk x=\"" + x + "\" y=\"0\" width=\"4\" height=\"1\">\n0,0,0,0\n"
                    + "</chunk>"))).as(x).hasValueSatisfying(error -> assertThat(error).contains("outside the grid"));
        }
        assertThat(readMap(infinite("<chunk x=\"0\" y=\"0\" width=\"8192\" height=\"1\">\n0\n</chunk>")))
                .hasValueSatisfying(error -> assertThat(error).contains("1 to 4096 on each side"));
        assertThat(readMap(String.format(HEAD, "1") + " <editorsettings>\n  <chunksize width=\"65536\" "
                + "height=\"65536\"/>\n </editorsettings>\n</map>\n"))
                .hasValueSatisfying(error -> assertThat(error).contains("<chunksize> is 65536 by 65536"));
        assertThat(readMap(infinite("<chunk x=\"16777212\" y=\"-16777216\" width=\"4\" height=\"1\">\n1,0,0,2\n"
                + "</chunk>"))).isEmpty();
    }

    @Test
    @DisplayName("an edited number is written as its new value, however few digits it changes")
    void neverLosesAnEdit() {
        final TileMap map = mapOf(finite("<objectgroup id=\"1\" name=\"o\">\n  <object id=\"1\" x=\"100.123456\" "
                + "y=\"1000000\"/>\n  <object id=\"2\" x=\"5286.7984\" y=\"166.7984\"/>\n </objectgroup>\n"));
        final ObjectSet<MapObject> objects = map.objects().values().iterator().next();

        assertThat(text(map)).contains("x=\"100.123456\" y=\"1000000\"", "x=\"5286.7984\" y=\"166.7984\"");
        objects.objects().forEach((id, object) -> objects.put(id, moved(object, object.tmxId() == 1
                ? new double[] {100.1234, 1000004.0} : new double[] {5286.7985, 166.7984})));
        assertThat(text(map)).contains("x=\"100.1234\" y=\"1000004\"", "x=\"5286.7985\" y=\"166.7984\"");
    }

    @Test
    @DisplayName("an attribute Tiled leaves out stays out, even where the element keeps its order")
    void leavesOutWhatTiledLeavesOut() {
        final TileMap map = mapOf(finite("<layer id=\"1\" name=\"a\" class=\"Cls\" width=\"1\" height=\"1\" "
                + "visible=\"0\" custom=\"x\">\n  <data encoding=\"csv\">\n0\n</data>\n </layer>\n"));

        assertThat(text(new TmxFormat(Target.V1_8).write(map))).contains("<layer id=\"1\" name=\"a\" width=\"1\" "
                + "height=\"1\" visible=\"0\" custom=\"x\">");
        final Layer layer = map.head().layers().get(0);
        final Layer shown = new Layer(layer.id(), layer.tmxId(), layer.kind(), layer.name(), layer.className(),
                layer.width(), layer.height(), true, layer.locked(), layer.opacity(), layer.tintColor(),
                layer.offsetX(), layer.offsetY(), layer.parallaxX(), layer.parallaxY(), layer.mode(),
                layer.properties(), layer.data(), layer.color(), layer.drawOrder(), layer.image(), layer.repeatX(),
                layer.repeatY(), layer.layers(), layer.spec(), layer.variant(), layer.form());
        final TileMap changed = new TileMap(CorpusSupport.withLayers(map.head(), shown), map.tiles(), map.objects(),
                map.data());
        assertThat(text(changed)).contains("<layer id=\"1\" name=\"a\" class=\"Cls\" width=\"1\" height=\"1\" "
                + "custom=\"x\">");
        assertThat(text(mapOf(finite("<layer id=\"1\" name=\"a\" width=\"1\" height=\"1\" visible=\"1\" "
                + "locked=\"0\">\n  <data encoding=\"csv\">\n0\n</data>\n </layer>\n")))).contains("visible=\"1\" "
                + "locked=\"0\"");
    }

    @Test
    @DisplayName("groups nested deeper than the readers allow are refused with a message")
    void guardsTheDepth() {
        final String deep = "<group id=\"1\" name=\"g\">".repeat(70) + "</group>".repeat(70);

        assertThat(readMap(finite(deep))).hasValueSatisfying(error -> assertThat(error)
                .contains("deeper than 64 levels"));
    }

    @Test
    @DisplayName("a document type is refused, and so are encodings other than UTF-8 and bytes that are not UTF-8")
    void refusesWhatItCannotKeep() {
        assertThat(readMap("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE map>\n<map/>\n"))
                .hasValueSatisfying(error -> assertThat(error).contains("declares a document type"));
        assertThat(readMap("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n<map/>\n"))
                .hasValueSatisfying(error -> assertThat(error).contains("declares the encoding ISO-8859-1"));
        final byte[] latin = "<?xml version=\"1.0\"?>\n<map class=\"\u00e9\"/>\n".getBytes(StandardCharsets.ISO_8859_1);
        assertThat(read(new TmxFormat(Target.CURRENT), TileMap.empty(), latin, FormatContext.empty()).error())
                .hasValueSatisfying(error -> assertThat(error).contains("not UTF-8"));
        assertThat(readMap(finite("<layer id=\"1\" name=\"a\" width=\"2\" height=\"1\">\n  <data encoding=\"csv\">"
                + "\n1,2\n</data>\n  <data encoding=\"csv\">\n3,4\n</data>\n </layer>\n")))
                .hasValueSatisfying(error -> assertThat(error).contains("more than one <data>"));
    }

    @Test
    @DisplayName("anything but properties inside <properties> is refused; empty members are written as Tiled does")
    void refusesStrangersInProperties() {
        for (final String inside : new String[] {"<propertie name=\"x\"/>", "<!-- note -->", "<?tool keep?>"}) {
            assertThat(readMap(finite("<properties>\n  <property name=\"a\" value=\"1\"/>\n  " + inside
                    + "\n </properties>\n"))).as(inside).hasValueSatisfying(error -> assertThat(error)
                    .contains("<properties> holds").contains(inside.substring(0, 4)));
            assertThat(readMap(finite("<properties>\n  <property name=\"p\" type=\"class\" propertytype=\"P\">\n"
                    + "   <properties>\n    " + inside + "\n   </properties>\n  </property>\n </properties>\n")))
                    .as(inside).hasValueSatisfying(error -> assertThat(error).contains("<properties> holds"));
        }
        final String tiled = finite("""
                <properties>
                  <property name="p" type="class" propertytype="P"/>
                 </properties>
                """);
        for (final String members : new String[] {"\n   <properties/>\n  ", "     <properties>\n</properties>"}) {
            final String once = text(mapOf(tiled.replace("P\"/>", "P\">" + members + "</property>")));
            assertThat(once).as(members).isEqualTo(tiled);
        }
    }

    @Test
    @DisplayName("an empty <properties/> is left out as Tiled leaves it out, and what is written reads back the same")
    void leavesOutEmptyProperties() {
        final TsxFormat format = new TsxFormat(Target.CURRENT);
        final String file = "<?r?><tileset name=\"\" tilewidth=\"0\" tileheight=\"0\" tilecount=\"0\" columns=\"0\">"
                + "<properties/>\r\n</tileset>\n";
        final String once = text(format.write(read(format, Tileset.empty(), bytes(file), FormatContext.empty())
                .result().orElseThrow()));
        final String twice = text(format.write(read(format, Tileset.empty(), bytes(once), FormatContext.empty())
                .result().orElseThrow()));

        assertThat(once).doesNotContain("properties");
        assertThat(twice).isEqualTo(once);
    }

    @Test
    @DisplayName("comments, instructions and line breaks after the root element come back")
    void keepsTheEpilog() {
        final String base = String.format(HEAD, "0").replace("\">\n", "\"/>");
        for (final String epilog : new String[] {"\n\n", "\n<!-- note -->\n", "\n<?tool keep?>", "", "<?map /><?l?l?>",
            "\n <?x?><?y 1?><?x in<?>", "<?x   spaced ?>\n", "<!-- a\rb -->"}) {
            assertThat(RoundTrip.check(new TmxFormat(Target.CURRENT), TileMap.empty(), bytes(base + epilog),
                    FormatContext.empty())).as(epilog).isNull();
        }
        assertThat(readMap(base + "\n<other/>\n")).isPresent();
        final String kept = finite("<editor><?tool keep?><view/></editor>\n");
        assertThat(RoundTrip.check(new TmxFormat(Target.CURRENT), TileMap.empty(), bytes(kept),
                FormatContext.empty())).isNull();
    }

    @Test
    @DisplayName("broken base64, a gzip stream with a wrong checksum and bytes after a stream are refused")
    void refusesBrokenData() {
        final String twoCells = "<layer id=\"1\" name=\"a\" width=\"2\" height=\"1\">\n  <data encoding=\"base64\"%s>"
                + "\n   %s\n  </data>\n </layer>\n";
        assertThat(readMap(finite(String.format(twoCells, "", "AQAA!AACAAAA")))).isPresent();
        assertThat(readMap(finite(String.format(twoCells, " compression=\"gzip\"",
                "H4sIAAAAAAAAA2NkYGBgAmIAfReBAwgAAAA=")))).hasValueSatisfying(error ->
                assertThat(error).contains("checksum or size does not match"));
        assertThat(readMap(finite(String.format(twoCells, " compression=\"zlib\"",
                "eJxjZGBgYAJiAAAYAAQAAA==")))).hasValueSatisfying(error ->
                assertThat(error).contains("other bytes after"));
        assertThat(readMap(finite(String.format(twoCells, "", "AQAAAAIAAAA=")))).isEmpty();
    }

    @Test
    @DisplayName("JSON escapes are read strictly, and deep nesting is refused before it could blow up on export")
    void readsJsonStrictly() {
        assertThat(readWorld("{\n    \"maps\": [\n    ],\n    \"type\": \"\\u+041\"\n}\n")).isPresent();
        assertThat(readWorld("{\n    \"maps\": [\n    ],\n    \"type\": \"\\ud800\"\n}\n")).isPresent();
        assertThat(readWorld("{\n    \"maps\": [\n    ],\n    \"type\": \"\\ud83d\\ude00\"\n}\n")).isEmpty();
        final String deep = "{\"x\":" + "[".repeat(250) + "]".repeat(250) + ",\"maps\":[]}";
        assertThat(readWorld(deep)).hasValueSatisfying(error -> assertThat(error).contains("deeper than 32"));
        assertThat(new ProjectFormat().readNew(FileSet.builder().add(ProjectFormat.FILE, bytes(deep)).build(),
                ProjectTypes.empty()).isError()).isTrue();
    }

    @Test
    @DisplayName("JSON is indented once per level, as Qt writes it")
    void indentsJsonOncePerLevel() {
        final String text = "{\n    \"maps\": [\n        {\n            \"fileName\": \"a.tmx\",\n            \"x\": 0,"
                + "\n            \"y\": 0\n        }\n    ],\n    \"nested\": {\n        \"deeper\": [\n            [\n"
                + "            ]\n        ]\n    },\n    \"type\": \"world\"\n}\n";

        assertThat(RoundTrip.check(new WorldFormat(), World.empty(), bytes(text), FormatContext.empty())).isNull();
        assertThat(QtJson.writtenSize(QtJson.parse(text).value(), 0, 4)).isGreaterThanOrEqualTo(text.length() - 1);
    }

    /**
     * Returns a finite map with layers.
     *
     * @param layers the layers' XML
     * @return the file
     */
    @NotNull
    private static String finite(@NotNull final String layers) {
        return String.format(HEAD, "0") + " " + layers + "</map>\n";
    }

    /**
     * Returns an infinite map with one CSV layer of chunks.
     *
     * @param chunks the chunks' XML
     * @return the file
     */
    @NotNull
    private static String infinite(@NotNull final String chunks) {
        return String.format(HEAD, "1") + " <layer id=\"1\" name=\"a\" width=\"4\" height=\"1\">\n  <data "
                + "encoding=\"csv\">\n   " + chunks + "\n  </data>\n </layer>\n</map>\n";
    }

    /**
     * Returns a layer of zlib data in which every cell holds one value, compressed hard.
     *
     * @param width  the columns
     * @param height the rows
     * @param value  the value of every cell
     * @return the layer's XML
     * @throws IOException never; the compression writes to memory
     */
    @NotNull
    private static String layer(final int width, final int height, final int value) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DeflaterOutputStream out = new DeflaterOutputStream(bytes, new Deflater(9))) {
            final int[] row = new int[width];
            Arrays.fill(row, value);
            final ByteBuffer buffer = ByteBuffer.allocate(width * 4).order(ByteOrder.LITTLE_ENDIAN);
            buffer.asIntBuffer().put(row);
            for (int index = 0; index < height; index++) {
                out.write(buffer.array());
            }
        }
        return "<layer id=\"1\" name=\"L\" width=\"" + width + "\" height=\"" + height + "\">\n  <data "
                + "encoding=\"base64\" compression=\"zlib\">\n   " + Base64.getEncoder().encodeToString(
                bytes.toByteArray()) + "\n  </data>\n </layer>\n";
    }

    /**
     * Returns an object at another position.
     *
     * @param object   the object
     * @param position the new x and y
     * @return the moved object
     */
    @NotNull
    private static MapObject moved(@NotNull final MapObject object, @NotNull final double[] position) {
        return new MapObject(position[0], position[1], object.tmxId(), object.order(), object.name(), object.type(),
                object.shape(), object.width(), object.height(), object.rotation(), object.gid(), object.visible(),
                object.opacity(), object.template(), object.points(), object.text(), object.properties(),
                object.form());
    }

    /**
     * Reads a map and returns its error.
     *
     * @param text the file
     * @return the error, or empty if the file reads
     */
    @NotNull
    private static Optional<String> readMap(@NotNull final String text) {
        return read(new TmxFormat(Target.CURRENT), TileMap.empty(), bytes(text), FormatContext.empty()).error();
    }

    /**
     * Reads a world and returns its error.
     *
     * @param text the file
     * @return the error, or empty if the file reads
     */
    @NotNull
    private static Optional<String> readWorld(@NotNull final String text) {
        return read(new WorldFormat(), World.empty(), bytes(text), FormatContext.empty()).error();
    }

    /**
     * Reads a map that must read.
     *
     * @param text the file
     * @return the map
     */
    @NotNull
    private static TileMap mapOf(@NotNull final String text) {
        return read(new TmxFormat(Target.CURRENT), TileMap.empty(), bytes(text), FormatContext.empty()).result()
                .orElseThrow();
    }

    /**
     * Reads a file with a format.
     *
     * @param <T>     the content type
     * @param format  the format
     * @param initial the content of a new document
     * @param bytes   the file
     * @param context the context
     * @return the result
     */
    @NotNull
    private static <T> DataResult<T> read(@NotNull final DocumentFormat<T> format,
                                          @NotNull final T initial,
                                          @NotNull final byte[] bytes,
                                          @NotNull final FormatContext context) {
        return format.readNew(FileSet.builder().add(format.shape().path().orElseThrow(), bytes).build(), initial,
                context);
    }

    /**
     * Writes a map as TMX text.
     *
     * @param map the map
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final TileMap map) {
        return text(new TmxFormat(Target.CURRENT).write(map));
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
     * Returns the UTF-8 bytes of a text.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
