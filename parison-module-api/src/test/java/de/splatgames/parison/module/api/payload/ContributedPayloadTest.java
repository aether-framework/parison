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

package de.splatgames.parison.module.api.payload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.payload.internal.PayloadMigration;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the data modules keep inside other modules' documents: {@link PayloadType}, {@link ContributedPayload} and
 * {@link PayloadDefinition}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContributedPayloadTest {

    /**
     * Reads the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The payload type of the tests.
     */
    private static final PayloadType SPOT = PayloadType.of(ModuleId.of("acme.npc"), "spot");

    @Test
    @DisplayName("a payload type has an id of its module and name, and parses back from it")
    void types() {
        assertThat(SPOT.id()).isEqualTo("acme.npc:spot");
        assertThat(SPOT).hasToString("acme.npc:spot");
        assertThat(SPOT.typeReference()).isEqualTo(new TypeReference("acme.npc:spot"));
        assertThat(PayloadType.parse("acme.npc:spot")).isEqualTo(SPOT);
        assertThat(PayloadType.parse("acme.npc")).isNull();
        assertThat(PayloadType.parse("npc:spot")).isNull();
        assertThat(PayloadType.parse("acme.npc:Spot")).isNull();
        assertThat(PayloadType.parse("acme.npc:spot:x")).isNull();
        assertThatThrownBy(() -> PayloadType.of(ModuleId.of("acme.npc"), "Spot"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid payload type name \"Spot\"");
        assertThatThrownBy(() -> PayloadType.of(null, "spot")).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a payload is stored as a map of its type, version and data, and decodes back to it")
    void storedForm() {
        final ContributedPayload payload = ContributedPayload.of(SPOT, new DataVersion(2), Spot.CODEC,
                new Spot("Bram", "down"));

        final JsonNode stored = ContributedPayload.CODEC.encodeStart(JsonNodeOps.INSTANCE, payload).getOrThrow(
                AssertionError::new);

        assertThat(stored.toString()).isEqualTo(
                "{\"$payload\":\"acme.npc:spot\",\"version\":2,\"data\":{\"character\":\"Bram\",\"facing\":\"down\"}}");
        assertThat(ContributedPayload.CODEC.parse(JsonNodeOps.INSTANCE, stored).result()).contains(payload);
        assertThat(payload.read(Spot.CODEC).result()).contains(new Spot("Bram", "down"));
    }

    @Test
    @DisplayName("the server's migration applies to payloads the codec decodes while it runs, and only then")
    void migratesWhereTheCodecDecodes() {
        final JsonNode stored = json("{\"$payload\":\"acme.npc:spot\",\"version\":1,\"data\":{\"npc\":\"Bram\"}}");
        final ContributedPayload migrated = new ContributedPayload(SPOT, new DataVersion(2),
                json("{\"character\":\"Bram\"}"));

        final ContributedPayload during = PayloadMigration.during(payload -> migrated,
                () -> ContributedPayload.CODEC.parse(JsonNodeOps.INSTANCE, stored).getOrThrow(AssertionError::new));
        final ContributedPayload untouched = PayloadMigration.during(payload -> null,
                () -> ContributedPayload.CODEC.parse(JsonNodeOps.INSTANCE, stored).getOrThrow(AssertionError::new));
        final ContributedPayload after = ContributedPayload.CODEC.parse(JsonNodeOps.INSTANCE, stored)
                .getOrThrow(AssertionError::new);

        assertThat(during).isEqualTo(migrated);
        assertThat(untouched.version()).isEqualTo(new DataVersion(1));
        assertThat(after.version()).isEqualTo(new DataVersion(1));
        assertThat(PayloadMigration.during(payload -> migrated, () -> error("{\"$payload\":\"acme.npc:spot\","
                + "\"version\":1,\"data\":{},\"x\":1}"))).startsWith("The payload acme.npc:spot has a field x");
    }

    @Test
    @DisplayName("decoding names what is wrong")
    void refusesOtherForms() {
        assertThat(error("[]")).isEqualTo("A contributed payload is a map with the fields $payload, version and data");
        assertThat(error("{\"version\":1,\"data\":{}}"))
                .isEqualTo("A contributed payload needs $payload, the id of its type");
        assertThat(error("{\"$payload\":\"spot\",\"version\":1,\"data\":{}}"))
                .isEqualTo("The $payload \"spot\" is not a payload type id such as acme.npc:spot");
        assertThat(error("{\"$payload\":\"acme.npc:spot\",\"version\":0,\"data\":{}}"))
                .isEqualTo("The payload acme.npc:spot needs version, a positive whole number");
        assertThat(error("{\"$payload\":\"acme.npc:spot\",\"version\":1.5,\"data\":{}}"))
                .isEqualTo("The payload acme.npc:spot needs version, a positive whole number");
        assertThat(error("{\"$payload\":\"acme.npc:spot\",\"version\":\"1\",\"data\":{}}"))
                .isEqualTo("The payload acme.npc:spot needs version, a positive whole number");
        assertThat(error("{\"$payload\":\"acme.npc:spot\",\"version\":1}"))
                .isEqualTo("The payload acme.npc:spot needs data");
        assertThat(error("{\"$payload\":\"acme.npc:spot\",\"version\":1,\"data\":{},\"extra\":true}"))
                .isEqualTo("The payload acme.npc:spot has a field extra; a payload has only $payload, version and "
                        + "data");
    }

    @Test
    @DisplayName("a payload copies its data in and out and rejects a version below 1")
    void copiesData() {
        final ObjectNode data = (ObjectNode) json("{\"character\":\"Bram\"}");
        final ContributedPayload payload = new ContributedPayload(SPOT, new DataVersion(1), data);

        data.put("character", "Aiko");
        ((ObjectNode) payload.data()).put("character", "Mira");

        assertThat(payload.data().toString()).isEqualTo("{\"character\":\"Bram\"}");
        assertThat(payload.withData(new DataVersion(2), json("{}")))
                .isEqualTo(new ContributedPayload(SPOT, new DataVersion(2), json("{}")));
        assertThatThrownBy(() -> new ContributedPayload(SPOT, new DataVersion(0), data))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The payload acme.npc:spot has data version 0; data versions start at 1");
    }

    @Test
    @DisplayName("a definition holds the type, its version and its bootstrap, and refuses a version below 1")
    void definitions() {
        final DataFixerBootstrap bootstrap = new SecondVersion();
        final PayloadDefinition definition = PayloadDefinition.of(SPOT, new DataVersion(2), bootstrap);

        assertThat(definition.type()).isEqualTo(SPOT);
        assertThat(definition.current()).isEqualTo(new DataVersion(2));
        assertThat(definition.bootstrap()).isSameAs(bootstrap);
        assertThat(definition).hasToString("PayloadDefinition[acme.npc:spot 2]");
        assertThatThrownBy(() -> PayloadDefinition.of(SPOT, new DataVersion(0), bootstrap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The payload type acme.npc:spot declares data version 0; data versions start at 1");
    }

    /**
     * Decodes a text and returns the error.
     *
     * @param text the JSON
     * @return the error message
     */
    @NotNull
    private static String error(@NotNull final String text) {
        return ContributedPayload.CODEC.parse(JsonNodeOps.INSTANCE, json(text)).error().orElseThrow();
    }

    /**
     * Reads JSON.
     *
     * @param text the JSON
     * @return the tree
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return MAPPER.readTree(text);
    }

    /**
     * The data of the test payloads.
     *
     * @param character the character
     * @param facing    the direction
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Spot(@NotNull String character, @NotNull String facing) {

        /**
         * The codec.
         */
        public static final Codec<Spot> CODEC = RecordCodecs.derive(Spot.class);
    }

    /**
     * A bootstrap with the schema of version 2 and no fix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SecondVersion implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        SecondVersion() {
        }

        /**
         * Registers the schema of version 2.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(2), new SimpleTypeRegistry()));
        }

        /**
         * Registers no fix.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // No older version.
        }
    }
}
