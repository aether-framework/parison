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
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PropertyContract;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link MapReferences}: what the schemas of other modules call a reference is found as one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapReferencesTest {

    /**
     * A module that is not one of Parison's own.
     */
    @NotNull
    private static final ModuleId ACME = ModuleId.of("acme.quests");

    /**
     * A reference kind of that module.
     */
    @NotNull
    private static final ReferenceKind QUEST = ReferenceKind.of(ACME, "quest", LocalizedText.of("Quest"));

    /**
     * A schema with a reference, a map, and a plain text.
     */
    @NotNull
    private static final PropertySchema SCHEMA = PropertySchema.builder().reference("quest", QUEST).map("leads")
            .text("note").build();

    /**
     * The contributions: an object kind, and a contract for maps and for tiles.
     */
    @NotNull
    private static final Extensions EXTENSIONS = Extensions.from(List.of(
            Contributed.of(MapApi.OBJECT_KINDS, ACME, ObjectKind.builder("giver").displayName(LocalizedText.of("Giver"))
                    .tmxType("quest_giver").schema(SCHEMA).build()),
            Contributed.of(MapApi.PROPERTY_CONTRACTS, ACME, PropertyContract.forMap(SCHEMA).build()),
            Contributed.of(MapApi.PROPERTY_CONTRACTS, ACME, PropertyContract.forTiles(SCHEMA).build())));

    /**
     * Properties that fill every field of the schema.
     */
    @NotNull
    private static final String PROPERTIES = """
            [{"name": "note", "value": "quest-1"}, {"name": "quest", "value": "quest-1"},
             {"name": "leads", "value": "map-2"}, {"name": "other", "value": "quest-1"}]""";

    @Test
    @DisplayName("the references of an outside module's object kind are found, a plain text and another type are not")
    void objects() {
        final JsonNode bucket = json("{\"a/b\": {\"type\": \"quest_giver\", \"properties\": " + PROPERTIES
                + "}, \"c\": {\"type\": \"tree\", \"properties\": " + PROPERTIES + "}}");

        assertThat(MapReferences.MAP.find(Optional.of(PartKey.of("objects/layer/0")), bucket,
                EXTENSIONS)).containsExactly(
                new FoundReference(QUEST.id(), "quest-1", null, "/a~1b/properties/1"),
                new FoundReference(MapApi.MAP_KIND.id(), "map-2", null, "/a~1b/properties/2"));
    }

    @Test
    @DisplayName("the locations among the default values of project types are found, inside classes and lists too")
    void defaults() {
        final String gate = "0a0a0a0a-0000-4000-8000-000000000001#gate";
        final JsonNode types = json("""
                {"types": [{"name": "empty"}, {"members": [
                  {"name": "note", "value": {"kind": "string", "text": "gate#1"}},
                  {"name": "opens", "value": {"kind": "string", "text": "@"}},
                  {"name": "door", "value": {"kind": "class", "text": "", "members": [
                    {"name": "to", "value": {"kind": "string", "text": "@"}}]}},
                  {"name": "ways", "value": {"kind": "list", "text": "", "items": [{"kind": "string", "text": "@"}]}},
                  {"name": "tint", "value": {"kind": "color", "text": "@"}}]}]}""".replace("@", gate));

        assertThat(MapReferences.TYPES.find(Optional.empty(), types, EXTENSIONS)).containsExactly(
                new FoundReference(MapReferences.DEFAULT_LOCATION_KIND.id(), gate, null,
                        "/types/1/members/1/value/text"),
                new FoundReference(MapReferences.DEFAULT_LOCATION_KIND.id(), gate, null,
                        "/types/1/members/2/value/members/0/value/text"),
                new FoundReference(MapReferences.DEFAULT_LOCATION_KIND.id(), gate, null,
                        "/types/1/members/3/value/items/0/text"));
    }

    @Test
    @DisplayName("the references of contracts are found in the map's own and its embedded tiles' properties")
    void contracts() {
        final JsonNode head = json("{\"properties\": " + PROPERTIES + ", \"tilesets\": [{\"embedded\": {\"tiles\": "
                + "[{\"properties\": " + PROPERTIES + "}]}}]}");

        assertThat(MapReferences.MAP.find(Optional.empty(), head, EXTENSIONS)).extracting(FoundReference::path)
                .containsExactly("/properties/1", "/properties/2", "/tilesets/0/embedded/tiles/0/properties/1",
                        "/tilesets/0/embedded/tiles/0/properties/2");
        assertThat(MapReferences.TILESET.find(Optional.empty(), json("{\"tiles\": [{\"properties\": " + PROPERTIES
                + "}]}"), EXTENSIONS)).extracting(FoundReference::path).containsExactly("/tiles/0/properties/1",
                "/tiles/0/properties/2");
    }

    @Test
    @DisplayName("without contributions nothing is found, and an empty value is no reference")
    void nothing() {
        final JsonNode empty = json("{\"properties\": [{\"name\": \"quest\", \"value\": \"\"}]}");

        assertThat(MapReferences.MAP.find(Optional.empty(), empty, EXTENSIONS)).isEmpty();
        assertThat(MapReferences.MAP.find(Optional.empty(), json("{\"properties\": " + PROPERTIES + "}"),
                Extensions.none())).isEmpty();
    }

    @Test
    @DisplayName("tiles read no contributions, and the objects of one map read them once")
    void readsContributionsOnce() {
        final AtomicInteger reads = new AtomicInteger();
        final Extensions counted = new CountedExtensions(reads);

        for (int chunk = 0; chunk < 100; chunk++) {
            assertThat(MapReferences.MAP.find(Optional.of(PartKey.of("tiles/layer/" + chunk + ",0")),
                    json("{\"data\": \"\"}"), counted)).isEmpty();
        }
        assertThat(reads).as("the reads for tiles").hasValue(0);

        final JsonNode bucket = json("{\"a\": {\"type\": \"quest_giver\", \"properties\": " + PROPERTIES + "}}");
        assertThat(MapReferences.MAP.find(Optional.of(PartKey.of("objects/layer/0")), bucket, counted)).hasSize(2);
        final int first = reads.get();
        for (int part = 1; part < 100; part++) {
            assertThat(MapReferences.MAP.find(Optional.of(PartKey.of("objects/layer/" + part)), bucket, counted))
                    .hasSize(2);
        }
        assertThat(reads).as("the reads for objects").hasValue(first);
        assertThat(MapReferences.MAP.find(Optional.of(PartKey.of("objects/layer/0")), bucket, Extensions.none()))
                .as("the contributions of another project").isEmpty();
    }

    /**
     * Reads a JSON text.
     *
     * @param text the text
     * @return its content
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return JsonMapper.shared().readTree(text);
    }

    /**
     * The contributions of the tests, counting how often they are read.
     *
     * @param reads counts the reads
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CountedExtensions(@NotNull AtomicInteger reads) implements Extensions {

        /**
         * Counts a read and answers it.
         *
         * @param point the extension point
         * @param <T>   the type of its contributions
         * @return the contributions
         */
        @NotNull
        @Unmodifiable
        @Override
        public <T> List<Contributed<T>> of(@NotNull final ExtensionPoint<T> point) {
            this.reads.incrementAndGet();
            return EXTENSIONS.of(point);
        }
    }
}
