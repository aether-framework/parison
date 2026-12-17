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

package de.splatgames.parison.translation;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.translation.table.TranslationTable;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the fix of translation tables from version 2 to 3, which makes room for the owner of a row: a field
 * {@code owner} stored before version 3 was never an owner and must not become one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationDataOwnerFieldsTest {

    /**
     * Reads and writes the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("migrates the golden version 2 table to exactly the golden version 3 table, field order included")
    void migratesTheGoldenTable() throws IOException {
        final JsonNode migrated = TranslationData.ownerFields(
                new Dynamic<>(JsonNodeOps.INSTANCE, resource("/migration/table-v2.json"))).value();

        assertThat(MAPPER.writeValueAsString(migrated))
                .isEqualTo(MAPPER.writeValueAsString(resource("/migration/table-v2-migrated.json")));
    }

    @Test
    @DisplayName("no row of the migrated golden table has an owner, and every renamed field is kept")
    void noRowClaimsAnOwner() throws IOException {
        final TranslationTable table = TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE,
                resource("/migration/table-v2-migrated.json")).getOrThrow(AssertionError::new);

        assertThat(table.entries()).allSatisfy(entry -> assertThat(entry.owner()).isEmpty());
        assertThat(table.entry("npc.mira.name").orElseThrow().unknownFields())
                .containsOnlyKeys("v2.v2.owner", "v2.owner");
        assertThat(table.entry("menu.start").orElseThrow().unknownFields()).containsOnlyKeys("v2.owner");
        assertThat(table.unknownFields()).containsOnlyKeys("owner");
        assertThat(table.entry("npc.mira.name").orElseThrow().texts().get("de").text()).isEqualTo("Mira");
    }

    @Test
    @DisplayName("a version 1 table goes through both fixes, so its field owner is renamed too")
    void versionOneTablesAreRenamedToo() {
        final JsonNode stored = MAPPER.readTree("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":\""
                + Fixtures.START_ID + "\",\"key\":\"a\",\"owner\":{\"document\":\"d\",\"slot\":\"name\","
                + "\"module\":\"core.npc\"},\"texts\":{\"en\":\"A\"}}]}");

        final JsonNode migrated = TranslationData.migrate(new Dynamic<>(JsonNodeOps.INSTANCE, stored.deepCopy()))
                .value();

        assertThat(migrated.get("entries").get(0).has("owner")).isFalse();
        assertThat(migrated.get("entries").get(0).get("v2.owner")).isEqualTo(stored.get("entries").get(0)
                .get("owner"));
    }

    @Test
    @DisplayName("content without the shape of a table is left as it is")
    void leavesMalformedContent() {
        final JsonNode odd = MAPPER.readTree("{\"entries\":[7,[\"owner\"]],\"owner\":1}");

        assertThat(TranslationData.ownerFields(new Dynamic<>(JsonNodeOps.INSTANCE, odd.deepCopy())).value())
                .isEqualTo(odd);
        final JsonNode list = MAPPER.readTree("[{\"owner\":1}]");
        assertThat(TranslationData.ownerFields(new Dynamic<>(JsonNodeOps.INSTANCE, list.deepCopy())).value())
                .isEqualTo(list);
    }

    /**
     * Reads a test resource.
     *
     * @param name the resource name
     * @return the JSON
     * @throws IOException if reading fails
     */
    @NotNull
    private static JsonNode resource(@NotNull final String name) throws IOException {
        try (InputStream input = Objects.requireNonNull(TranslationDataOwnerFieldsTest.class
                .getResourceAsStream(name), name)) {
            return MAPPER.readTree(input);
        }
    }
}
