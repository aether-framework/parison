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

package de.splatgames.parison.dialog.document;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.api.document.DialogAnswer;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads three stored conversations and writes them again: a greeting, a quest and a hub. The files are the stored form
 * of version 1, so a test that fails here means that a later version needs a migration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogGoldenTest {

    private static final String FLAG =
            "0193b0a0-0000-7000-8000-000000000001#0193b0a0-0000-7000-8000-0000000000f1";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @ParameterizedTest
    @ValueSource(strings = {"greeting", "quest", "hub"})
    @DisplayName("a stored conversation is written again exactly as it was, and every node is understood")
    void survives(@NotNull final String name) throws IOException {
        final JsonNode stored = golden(name);
        final DialogDocument dialog = read(stored);

        assertThat(JSON.writeValueAsString(DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, dialog).result()
                .orElseThrow())).isEqualTo(JSON.writeValueAsString(stored));
        assertThat(dialog.nodes()).extracting(DialogNode::body)
                .noneMatch(NodeBody.Unknown.class::isInstance);
    }

    @Test
    @DisplayName("the greeting has no answers and one line of each of the two")
    void greeting() throws IOException {
        final DialogDocument dialog = read(golden("greeting"));

        assertThat(dialog.answers()).isEmpty();
        assertThat(dialog.speakers()).extracting(participant -> participant.id()).containsExactly("mira", "player");
    }

    @Test
    @DisplayName("the quest names the flag, the variable, the scene and the character it uses")
    void quest() throws IOException {
        final JsonNode stored = golden("quest");

        assertThat(references(stored)).containsOnly(
                "0193b0a0-0000-7000-8000-000000000001",
                "0193b0a0-0000-7000-8000-000000000002",
                "0193b0a0-0000-7000-8000-000000000003",
                "0193b0a0-0000-7000-8000-000000000003#0193b0a0-0000-7000-8000-0000000000e1",
                "0193b0a0-0000-7000-8000-000000000004",
                FLAG,
                "0193b0a0-0000-7000-8000-000000000001#0193b0a0-0000-7000-8000-0000000000f2");
        assertThat(references(stored)).filteredOn(FLAG::equals).hasSize(3);
    }

    @Test
    @DisplayName("the hub offers its three topics, jumps back to them and keeps the node of another module")
    void hub() throws IOException {
        final DialogDocument dialog = read(golden("hub"));

        assertThat(dialog.answers()).extracting(DialogAnswer::toString)
                .containsExactly("DialogAnswer[topics.tower]", "DialogAnswer[topics.rumor]",
                        "DialogAnswer[topics.bye]");
        assertThat(dialog.nodes()).extracting(DialogNode::body).contains(new NodeBody.Jump("topics"))
                .hasAtLeastOneElementOfType(NodeBody.Added.class);
    }

    @NotNull
    private static List<String> references(@NotNull final JsonNode stored) {
        return References.find(DialogDocument.CODEC, stored).result().orElseThrow().stream()
                .map(FoundReference::target).toList();
    }

    @NotNull
    private static DialogDocument read(@NotNull final JsonNode stored) {
        final var result = DialogDocument.CODEC.parse(JsonNodeOps.INSTANCE, stored);
        assertThat(result.error()).isEmpty();
        return result.result().orElseThrow();
    }

    @NotNull
    private static JsonNode golden(@NotNull final String name) throws IOException {
        try (InputStream stream = Objects.requireNonNull(
                DialogGoldenTest.class.getResourceAsStream("/golden/" + name + "-v1.json"))) {
            return JSON.readTree(stream);
        }
    }
}
