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

package de.splatgames.parison.module.api.format.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the JSON and YAML text {@link TreeText} writes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TreeTextTest {

    @Test
    @DisplayName("writes YAML without document marker, quotes every string value and every ambiguous key")
    void writesYaml() {
        final ObjectNode tree = (ObjectNode) JsonNodeOps.INSTANCE.emptyMap();
        tree.put("menu.start", "Start");
        tree.put("answer", "yes");
        tree.put("version", "1.0");
        tree.put("long", "x".repeat(150));
        tree.put("no", "a");
        tree.put("null", "b");
        tree.put("1", "c");
        tree.put("on", "d");

        assertThat(TreeText.yaml(tree)).isEqualTo("menu.start: \"Start\"\n"
                + "answer: \"yes\"\n"
                + "version: \"1.0\"\n"
                + "long: \"" + "x".repeat(150) + "\"\n"
                + "\"no\": \"a\"\n"
                + "\"null\": \"b\"\n"
                + "\"1\": \"c\"\n"
                + "\"on\": \"d\"\n");
        assertThat(TreeText.yaml(JsonNodeOps.INSTANCE.emptyMap())).isEqualTo("{}\n");
    }

    @Test
    @DisplayName("writes indented JSON ending with a line break")
    void writesJson() {
        final ObjectNode tree = (ObjectNode) JsonNodeOps.INSTANCE.emptyMap();
        tree.put("a", "b");

        assertThat(TreeText.json(tree)).isEqualTo("{\n  \"a\" : \"b\"\n}\n");
    }

    @Test
    @DisplayName("reads YAML and JSON back, an empty text as null, malformed text as an error")
    void readsText() {
        final JsonNode yaml = TreeText.parseYaml("menu:\n  start: Start\nanswer: yes\nversion: 1\n").getOrThrow(
                IllegalStateException::new);

        assertThat(yaml.get("menu").get("start").stringValue()).isEqualTo("Start");
        assertThat(yaml.get("answer").stringValue()).isEqualTo("yes");
        assertThat(yaml.get("version").isNumber()).isTrue();
        assertThat(TreeText.parseYaml("").getOrThrow(IllegalStateException::new).isNull()).isTrue();
        assertThat(TreeText.parseYaml("a: [").isError()).isTrue();
        assertThat(TreeText.parseJson("{\"a\": \"b\"}").getOrThrow(IllegalStateException::new).get("a")
                .stringValue()).isEqualTo("b");
        assertThat(TreeText.parseJson("  ").getOrThrow(IllegalStateException::new).isNull()).isTrue();
        assertThat(TreeText.parseJson("{").isError()).isTrue();
        assertThatThrownBy(() -> TreeText.parseYaml(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> TreeText.parseJson(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("what YAML writes, YAML reads back unchanged")
    void roundTripsYaml() {
        final ObjectNode tree = (ObjectNode) JsonNodeOps.INSTANCE.emptyMap();
        tree.put("no", "yes");
        tree.put("menu.start", "Start \"now\"\n");

        assertThat(TreeText.parseYaml(TreeText.yaml(tree)).getOrThrow(IllegalStateException::new)).isEqualTo(tree);
    }
}
