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

package de.splatgames.parison.module.api.payload.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link PayloadSearch}: payloads are found exactly where a host's codec decodes them, with their places in the
 * host's encoding, as they are stored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PayloadSearchTest {

    /**
     * Reads the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A payload type of the tests.
     */
    private static final PayloadType SPOT = PayloadType.of(ModuleId.of("acme.npc"), "spot");

    @Test
    @DisplayName("payloads are found at their places in the host's encoding, in encoding order, equal ones twice")
    void places() {
        final JsonNode content = json("""
                {"items": [
                  {"name": "a", "payloads": [
                    {"$payload": "acme.npc:spot", "version": 1, "data": {"x": 1}},
                    {"$payload": "acme.npc:spot", "version": 1, "data": {"x": 1}}]},
                  {"name": "b/~", "payloads": []},
                  {"name": "c", "payloads": [{"$payload": "acme.npc:spot", "version": 3, "data": "text"}]}],
                 "named": {"k/1": {"$payload": "acme.npc:spot", "version": 2, "data": null}}}
                """);

        final List<PayloadSearch.Found> found = PayloadSearch.find(Host.CODEC, content).result().orElseThrow();

        assertThat(found).extracting(PayloadSearch.Found::path).containsExactly("/items/0/payloads/0",
                "/items/0/payloads/1", "/items/2/payloads/0", "/named/k~11");
        assertThat(found.get(2).payload()).isEqualTo(new ContributedPayload(SPOT, new DataVersion(3),
                json("\"text\"")));
        for (final PayloadSearch.Found each : found) {
            assertThat(content.at(each.path())).isEqualTo(ContributedPayload.CODEC.encodeStart(JsonNodeOps.INSTANCE,
                    each.payload()).result().orElseThrow());
        }
    }

    @Test
    @DisplayName("payloads are found as stored: a migration in place does not change them")
    void onlyDeclared() {
        final JsonNode content = json("""
                {"items": [{"name": "a", "payloads": [{"$payload": "acme.npc:spot", "version": 1, "data": 1}]}],
                 "named": {}}
                """);

        final List<PayloadSearch.Found> found = PayloadMigration.during(payload -> payload.withData(
                new DataVersion(9), json("0")), () -> PayloadSearch.find(Host.CODEC, content).result().orElseThrow());

        assertThat(found).hasSize(1);
        assertThat(found.getFirst().payload().version()).isEqualTo(new DataVersion(1));
        assertThat(found.getFirst().path()).isEqualTo("/items/0/payloads/0");
    }

    @Test
    @DisplayName("content that does not decode answers the codec's error, and a host without payloads answers none")
    void errors() {
        assertThat(PayloadSearch.find(Host.CODEC, json("{\"items\": 3}")).isError()).isTrue();
        assertThat(PayloadSearch.find(Item.CODEC, json("{\"name\": \"a\"}")).result().orElseThrow()).isEmpty();
        assertThat(PayloadSearch.find(ContributedPayload.CODEC, json(
                "{\"$payload\": \"acme.npc:spot\", \"version\": 1, \"data\": 1}")).result().orElseThrow())
                .extracting(PayloadSearch.Found::path).containsExactly("");
    }

    /**
     * Reads JSON.
     *
     * @param text the JSON text
     * @return the tree
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return MAPPER.readTree(text);
    }

    /**
     * A host document whose items carry payloads, and payloads by name.
     *
     * @param items the items
     * @param named payloads by name
     */
    public record Host(@NotNull List<Item> items, @NotNull Map<String, ContributedPayload> named) {

        /**
         * The host's codec.
         */
        public static final Codec<Host> CODEC = RecordCodecs.derive(Host.class);
    }

    /**
     * An item of a host.
     *
     * @param name     its name
     * @param payloads the payloads attached to it
     */
    public record Item(@NotNull String name, @NotNull List<ContributedPayload> payloads) {

        /**
         * The item's codec.
         */
        public static final Codec<Item> CODEC = RecordCodecs.derive(Item.class);
    }
}
