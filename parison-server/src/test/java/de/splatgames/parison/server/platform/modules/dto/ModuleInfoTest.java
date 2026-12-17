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

package de.splatgames.parison.server.platform.modules.dto;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.work.ProgressState;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests how the names and descriptions of a module look in the module list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleInfoTest {

    /**
     * Writes and reads the responses the way the server does, with its defaults.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("a module without translations or descriptions leaves the new fields out")
    void leavesOutAbsentTexts() {
        final ModuleInfo info = new ModuleInfo("a.jar", "ACTIVE", "acme.a", "1.0.0", "A", Map.of(), "package", null,
                List.of(), List.of(new ModuleInfo.DocumentInfo("doc", 1, List.of("csv"), null, null, List.of())),
                List.of(), null, null, null);

        final JsonNode tree = MAPPER.valueToTree(info);

        assertThat(tree.has("displayNames")).isFalse();
        assertThat(tree.has("description")).isFalse();
        assertThat(tree.has("activities")).isFalse();
        assertThat(tree.get("documents").get(0).propertyNames()).containsExactly("name", "dataVersion", "formats");
    }

    @Test
    @DisplayName("translations, descriptions and format texts are written with their translations")
    void writesTexts() {
        final ModuleInfo.Localized csv = new ModuleInfo.Localized("CSV", Map.of("de", "CSV (eine Tabelle)"));
        final ModuleInfo info = new ModuleInfo("a.jar", "ACTIVE", "acme.a", "1.0.0", "Dialogue",
                Map.of("ja", "会話", "de", "Dialoge"), null, new ModuleInfo.Localized("Conversations", Map.of()),
                List.of(), List.of(new ModuleInfo.DocumentInfo("doc", 1, List.of("csv"),
                        new ModuleInfo.Localized("Dialogue tree", Map.of("de", "Dialogbaum")), null,
                        List.of(new ModuleInfo.FormatInfo("csv", csv, new ModuleInfo.Localized("For spreadsheets",
                                Map.of()))))), List.of(), null, null, null);

        final JsonNode tree = MAPPER.valueToTree(info);

        assertThat(tree.get("displayNames").propertyNames()).containsExactly("de", "ja");
        assertThat(tree.get("description").get("text").asString()).isEqualTo("Conversations");
        final JsonNode document = tree.get("documents").get(0);
        assertThat(document.get("displayName").get("translations").get("de").asString()).isEqualTo("Dialogbaum");
        assertThat(document.has("description")).isFalse();
        final JsonNode format = document.get("formatDetails").get(0);
        assertThat(format.get("name").asString()).isEqualTo("csv");
        assertThat(format.get("displayName").get("translations").get("de").asString())
                .isEqualTo("CSV (eine Tabelle)");
        assertThat(format.get("description").get("text").asString()).isEqualTo("For spreadsheets");
    }

    @Test
    @DisplayName("a format's extension is written when it has one and left out when it has none")
    void writesFormatExtensions() {
        final ModuleInfo.Localized name = new ModuleInfo.Localized("Pitch", Map.of());
        final JsonNode with = MAPPER.valueToTree(new ModuleInfo.FormatInfo("pitch", name, null, ".md"));
        final JsonNode without = MAPPER.valueToTree(new ModuleInfo.FormatInfo("all", name, null));
        assertThat(with.get("extension").asString()).isEqualTo(".md");
        assertThat(without.has("extension")).isFalse();
    }

    @Test
    @DisplayName("activities and queues are written with their translations, left out when empty, exclusive when set")
    void writesActivitiesAndQueues() {
        final ModuleInfo.Localized paint = new ModuleInfo.Localized("Paint maps", Map.of("de", "Karten malen"));
        final ModuleInfo.QueueInfo spawns = new ModuleInfo.QueueInfo("unplaced-spawns",
                new ModuleInfo.Localized("Unplaced spawn points", Map.of()), ProgressState.PROBLEM,
                List.of("paint-maps"), false);
        final ModuleInfo.QueueInfo regions = new ModuleInfo.QueueInfo("unnamed-regions",
                new ModuleInfo.Localized("Regions to name", Map.of()), ProgressState.MISSING,
                List.of("paint-maps"), true);
        final ModuleInfo info = new ModuleInfo("a.jar", "ACTIVE", "acme.maps", "1.0.0", "Maps", Map.of(), null, null,
                List.of(), List.of(new ModuleInfo.DocumentInfo("map", 1, List.of(), null, null, List.of(),
                        List.of(spawns, regions)), new ModuleInfo.DocumentInfo("tileset", 1, List.of(), null, null,
                        List.of())), List.of(), null, null, null, List.of(new ModuleInfo.ActivityInfo("paint-maps",
                        paint, null, List.of("map"), false)));

        final JsonNode tree = MAPPER.valueToTree(info);

        assertThat(tree.get("activities").toString()).isEqualTo("[{\"id\":\"paint-maps\",\"displayName\":"
                + "{\"text\":\"Paint maps\",\"translations\":{\"de\":\"Karten malen\"}},\"areas\":[\"map\"],"
                + "\"perLanguage\":false}]");
        assertThat(tree.get("documents").get(0).get("queues").toString()).isEqualTo("[{\"id\":\"unplaced-spawns\","
                + "\"name\":{\"text\":\"Unplaced spawn points\",\"translations\":{}},\"state\":\"PROBLEM\","
                + "\"activities\":[\"paint-maps\"]},{\"id\":\"unnamed-regions\",\"name\":{\"text\":\"Regions to "
                + "name\",\"translations\":{}},\"state\":\"MISSING\",\"activities\":[\"paint-maps\"],"
                + "\"exclusive\":true}]");
        assertThat(tree.get("documents").get(1).has("queues")).isFalse();
    }

    @Test
    @DisplayName("a document type's own icon is written, and left out for a type that shows its module's")
    void writesDocumentIcon() {
        final ModuleInfo info = new ModuleInfo("a.jar", "ACTIVE", "acme.maps", "1.0.0", "Maps", Map.of(), "map", null,
                List.of(), List.of(new ModuleInfo.DocumentInfo("map", 1, List.of(), null, null, List.of()),
                        new ModuleInfo.DocumentInfo("tileset", 1, List.of(), null, null, List.of(), List.of(),
                                List.of(), "grid-3x3")), List.of(), null, null, null);

        final JsonNode tree = MAPPER.valueToTree(info);

        assertThat(tree.get("documents").get(0).has("icon")).isFalse();
        assertThat(tree.get("documents").get(1).get("icon").asString()).isEqualTo("grid-3x3");
    }
}
