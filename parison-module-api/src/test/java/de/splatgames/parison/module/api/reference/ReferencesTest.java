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

package de.splatgames.parison.module.api.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Either;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.testing.Patience;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link References}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class ReferencesTest {

    /**
     * Parses the JSON of the cases.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The id text of the first file.
     */
    private static final String FIRST = "0193f0c4-1111-7000-8000-000000000001";

    /**
     * The id text of the second file.
     */
    private static final String SECOND = "0193f0c4-1111-7000-8000-000000000002";

    /**
     * The kind of the tiles of the alternatives.
     */
    private static final ReferenceKind TILE = ReferenceKind.of(ModuleId.of("acme.maps"), "tile",
            LocalizedText.of("Tile"));

    /**
     * A tile reference, a marked record.
     *
     * @param id the tile's number
     */
    public record Tile(int id) {
        /**
         * The marked codec.
         */
        public static final Codec<Tile> CODEC = TILE.codec(RecordCodecs.derive(Tile.class),
                tile -> String.valueOf(tile.id()));
    }

    /**
     * The same shape as a tile, not marked.
     *
     * @param id the tile's number
     */
    public record PlainTile(int id) {
    }

    /**
     * A weight.
     *
     * @param v the value
     */
    public record Weight(int v) {
    }

    /**
     * The left branch: a marked tile and a weight.
     *
     * @param x the tile
     * @param w the weight
     */
    public record Marked(Tile x, Weight w) {
        /**
         * The derived codec.
         */
        public static final Codec<Marked> CODEC = RecordCodecs.derive(Marked.class);
    }

    /**
     * The right branch: a tile that is no reference.
     *
     * @param x the tile
     */
    public record Bare(PlainTile x) {
        /**
         * The derived codec.
         */
        public static final Codec<Bare> CODEC = RecordCodecs.derive(Bare.class);
    }

    /**
     * A value that decodes from a number and never encodes.
     *
     * @param v the number
     */
    public record Never(int v) {
        /**
         * The codec, whose encoding always fails.
         */
        public static final Codec<Never> CODEC = Codecs.INT.flatXmap(v -> DataResult.success(new Never(v)),
                never -> DataResult.error("A never is never written"));
    }

    /**
     * A marked tile followed by a value that cannot be encoded.
     *
     * @param x the tile
     * @param w the value
     */
    public record Failing(Tile x, Never w) {
        /**
         * The derived codec.
         */
        public static final Codec<Failing> CODEC = RecordCodecs.derive(Failing.class);
    }

    /**
     * A sprite of a sheet.
     *
     * @param name  the sprite's name
     * @param image its image
     */
    public record Sprite(String name, AssetRef image) {
    }

    /**
     * A sheet with references in every place a derived codec reaches.
     *
     * @param title   the title
     * @param cover   an optional cover
     * @param sprites sprites in a list
     * @param byName  images by name
     */
    public record Sheet(String title, Optional<AssetRef> cover, List<Sprite> sprites, Map<String, AssetRef> byName) {
    }

    /**
     * Decodes every reference twice from the same node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Twice implements Codec<AssetRef> {

        /**
         * Creates the codec.
         */
        Twice() {
        }

        /**
         * Encodes as {@link AssetRef#CODEC}.
         *
         * @param <T>    the data representation
         * @param input  the reference
         * @param ops    the operations
         * @param prefix passed on
         * @return the encoding
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final AssetRef input, @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            return AssetRef.CODEC.encode(input, ops, prefix);
        }

        /**
         * Decodes the node twice with {@link AssetRef#CODEC}.
         *
         * @param <T>   the data representation
         * @param ops   the operations
         * @param input the node
         * @return the second decoding
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<AssetRef, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            final DataResult<Pair<AssetRef, T>> first = AssetRef.CODEC.decode(ops, input);
            return first.isError() ? first : AssetRef.CODEC.decode(ops, input);
        }
    }

    /**
     * The derived codec of {@link Sheet}.
     */
    private static final Codec<Sheet> SHEET = RecordCodecs.derive(Sheet.class);

    @Test
    @DisplayName("references in optionals, lists of records and maps are found in decoding order with their paths")
    void findsEverywhere() {
        final JsonNode content = MAPPER.readTree("{\"title\":\"t\",\"cover\":{\"asset\":\"" + FIRST + "\"},"
                + "\"sprites\":[{\"name\":\"a\",\"image\":{\"asset\":\"" + SECOND + "\",\"revision\":4}},"
                + "{\"name\":\"b\",\"image\":{\"asset\":\"" + FIRST + "\"}}],"
                + "\"byName\":{\"a/b~c\":{\"asset\":\"" + SECOND + "\"}}}");

        final List<FoundReference> found = References.find(SHEET, content).result().orElseThrow();

        assertThat(found).containsExactly(
                new FoundReference("asset", FIRST, null, "/cover"),
                new FoundReference("asset", SECOND, 4, "/sprites/0/image"),
                new FoundReference("asset", FIRST, null, "/sprites/1/image"),
                new FoundReference("asset", SECOND, null, "/byName/a~1b~0c"));
    }

    @Test
    @DisplayName("content without references gives an empty list")
    void findsNothing() {
        final JsonNode content = MAPPER.readTree("{\"title\":\"t\"}");

        assertThat(References.find(SHEET, content).result()).contains(List.of());
    }

    @Test
    @DisplayName("content the codec refuses gives the codec's error")
    void reportsDecodeErrors() {
        final JsonNode content = MAPPER.readTree("{\"title\":\"t\",\"cover\":{\"asset\":\"nope\"}}");

        assertThat(References.find(SHEET, content).error())
                .hasValueSatisfying(message -> assertThat(message).contains("not an id"));
    }

    @Test
    @DisplayName("a module's own kind is found with the target id its codec gives")
    void findsModuleKinds() {
        final ReferenceKind member = ReferenceKind.of(ModuleId.of("acme.cast"), "member",
                LocalizedText.of("Member"));
        final Codec<List<String>> members = Codecs.list(member.codec(Codecs.STRING, name -> "cast:" + name));

        final List<FoundReference> found = References.find(members, MAPPER.readTree("[\"mia\",\"jon\"]")).result()
                .orElseThrow();

        assertThat(found).containsExactly(new FoundReference("acme.cast/member", "cast:mia", null, "/0"),
                new FoundReference("acme.cast/member", "cast:jon", null, "/1"));
    }

    @Test
    @DisplayName("a codec that decodes a node twice still reports one reference")
    void reportsNodesOnce() {
        final Codec<AssetRef> twice = new Twice();

        assertThat(References.find(twice, MAPPER.readTree("{\"asset\":\"" + FIRST + "\"}")).result())
                .hasValueSatisfying(found -> assertThat(found).hasSize(1));
    }

    @Test
    @DisplayName("equal small numbers, booleans and texts at several places are each a reference of their own")
    void findsSharedScalars() {
        final ReferenceKind tile = ReferenceKind.of(ModuleId.of("acme.maps"), "tile", LocalizedText.of("Tile"));
        final Codec<List<Integer>> tiles = Codecs.list(tile.codec(Codecs.INT, String::valueOf));
        final Codec<List<Boolean>> flags = Codecs.list(tile.codec(Codecs.BOOL, String::valueOf));
        final Codec<List<String>> names = Codecs.list(tile.codec(Codecs.STRING, name -> "n" + name));

        final List<FoundReference> numbers = References.find(tiles, MAPPER.readTree("[5,5,5,42,42]")).result()
                .orElseThrow();
        final List<FoundReference> booleans = References.find(flags, MAPPER.readTree("[true,true]")).result()
                .orElseThrow();
        final List<FoundReference> texts = References.find(names, MAPPER.readTree("[\"\",\"\"]")).result()
                .orElseThrow();

        assertThat(numbers).containsExactly(new FoundReference("acme.maps/tile", "5", null, "/0"),
                new FoundReference("acme.maps/tile", "5", null, "/1"),
                new FoundReference("acme.maps/tile", "5", null, "/2"),
                new FoundReference("acme.maps/tile", "42", null, "/3"),
                new FoundReference("acme.maps/tile", "42", null, "/4"));
        assertThat(booleans).extracting(FoundReference::path).containsExactly("/0", "/1");
        assertThat(texts).extracting(FoundReference::path).containsExactly("/0", "/1");
    }

    @Test
    @DisplayName("a reference only a failed branch of either read is not reported")
    void ignoresFailedEitherBranches() {
        final Codec<Either<Marked, Bare>> either = Codecs.either(Marked.CODEC, Bare.CODEC);

        final List<FoundReference> found = References.find(either, MAPPER.readTree("{\"x\":{\"id\":77}}")).result()
                .orElseThrow();
        final List<FoundReference> left = References.find(either, MAPPER.readTree(
                "{\"x\":{\"id\":77},\"w\":{\"v\":1}}")).result().orElseThrow();

        assertThat(found).isEmpty();
        assertThat(left).containsExactly(new FoundReference("acme.maps/tile", "77", null, "/x"));
    }

    @Test
    @DisplayName("a reference an alternative encoded before it failed is not reported")
    void ignoresFailedAlternatives() {
        final Codec<Integer> left = Failing.CODEC.xmap(failing -> failing.x().id(),
                id -> new Failing(new Tile(id), new Never(0)));
        final Codec<Integer> right = Bare.CODEC.xmap(bare -> bare.x().id(), id -> new Bare(new PlainTile(id)));
        final Codec<Integer> either = left.orElse(right);

        final List<FoundReference> found = References.find(either, MAPPER.readTree(
                "{\"x\":{\"id\":77},\"w\":1}")).result().orElseThrow();

        assertThat(found).isEmpty();
    }

    @Test
    @DisplayName("a search on another thread does not see references decoded outside it")
    void searchesStayOnTheirThread() throws Exception {
        final JsonNode content = MAPPER.readTree("{\"title\":\"t\",\"cover\":{\"asset\":\"" + FIRST + "\"}}");
        final CompletableFuture<List<FoundReference>> other = CompletableFuture.supplyAsync(
                () -> References.find(Codecs.STRING, MAPPER.readTree("\"x\"")).result().orElseThrow());

        assertThat(SHEET.parse(JsonNodeOps.INSTANCE, content).isSuccess()).isTrue();

        assertThat(other.get(Patience.seconds(10), TimeUnit.SECONDS)).isEmpty();
        assertThat(References.find(SHEET, content).result().orElseThrow()).hasSize(1);
    }

    @Test
    @DisplayName("null arguments are refused")
    void refusesNull() {
        assertThatThrownBy(() -> References.find(null, MAPPER.readTree("{}")))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> References.find(SHEET, null)).isInstanceOf(NullPointerException.class);
    }
}
