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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks that the stored form of a conversation loses nothing, whatever it holds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogDocumentTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @DisplayName("a new conversation is read back as it was written")
    void freshRoundTrip() {
        final JsonNode stored = DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, DialogDocument.fresh())
                .result().orElseThrow();
        assertThat(decode(stored).result()).contains(DialogDocument.fresh());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"kind\":\"line\",\"line\":{\"speaker\":\"mira\",\"later\":1}",
            "\"kind\":\"choice\",\"choice\":{\"answers\":[{\"id\":\"yes\",\"later\":[1]},{\"id\":\"no\"}]}",
            "\"kind\":\"change\",\"effects\":[]",
            "\"kind\":\"jump\",\"target\":\"gone\"",
            "\"kind\":\"call\",\"waits\":false,\"scene\":{\"document\":\"019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f\"}",
            "\"kind\":\"end\"",
            "\"kind\":\"contributed\",\"payload\":{\"$payload\":\"acme.songs:song\",\"version\":3,"
                    + "\"data\":{\"title\":null}}",
            "\"kind\":\"contributed\",\"payload\":{\"$payload\":\"acme.songs:song\"}",
            "\"kind\":\"choice\",\"choice\":{\"answers\":[{\"id\":\"a123456789a123456789a123456789a123456\"}]}",
            "\"kind\":\"sing\",\"song\":{\"verses\":[1,2,null]}",
            "\"kind\":\"line\",\"line\":7",
            "\"kind\":\"call\",\"waits\":\"maybe\"",
            "\"kind\":5",
            "\"noKind\":true"})
    @DisplayName("every kind of node, known, unknown or malformed, comes back with all its fields")
    void nodeRoundTrip(@NotNull final String body) {
        final JsonNode stored = JSON.readTree("{\"key\":\"hello\",\"note\":\"At the well\",\"cast\":[],\"nodes\":["
                + "{\"id\":\"n1\",\"in\":{\"node\":\"gone\",\"outcome\":\"yes\",\"later\":2},\"name\":\"Hub\","
                + "\"extra\":{\"a\":null}," + body + "}],\"future\":[true]}");
        final DialogDocument read = decode(stored).result().orElseThrow();
        assertThat(DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, read).result()).contains(stored);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[{\"kind\":\"end\"}]", "[{\"id\":\"A B\",\"kind\":\"end\"}]",
            "[{\"id\":\"a\",\"kind\":\"end\"},{\"id\":\"a\",\"kind\":\"sing\"}]"})
    @DisplayName("a missing, malformed or repeated id is refused")
    void badIds(@NotNull final String nodes) {
        assertThat(decode(JSON.readTree("{\"key\":\"\",\"cast\":[],\"nodes\":" + nodes + "}")).isError()).isTrue();
    }

    @Test
    @DisplayName("the longest id of a node with the longest id of an answer is read, and its text has a name that fits")
    void longestIds() {
        final String node = "n".repeat(TextNames.MAX_ID_LENGTH);
        final String answer = "a".repeat(TextNames.MAX_ID_LENGTH);

        final DialogDocument read = decode(choice(node, answer)).result().orElseThrow();

        assertThat(read.nodes()).hasSize(1);
        assertThat(TextNames.ofAnswer(node, answer)).hasSize(77);
        assertThat(TextSlot.builder(TextNames.ofAnswer(node, answer)).build().name())
                .hasSize(2 + 36 + 3 + 36);
    }

    @ParameterizedTest
    @ValueSource(ints = {37, 38, 40})
    @DisplayName("an id beyond the limit is refused for a node and for an answer, and a stored choice with one is kept "
            + "as it is, beside the answers that can be read")
    void idsBeyondTheLimit(final int length) {
        final String longest = "a".repeat(TextNames.MAX_ID_LENGTH);

        assertThat(decode(choice("n".repeat(length), longest)).isError()).isTrue();
        final String answer = "a".repeat(length);
        assertThatThrownBy(() -> Answer.builder(answer))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(answer);
        // Read from storage it is kept as it is, as every node that is not understood is, and never taken as a choice.
        final DialogDocument read = decode(choice("n".repeat(TextNames.MAX_ID_LENGTH), answer)).result().orElseThrow();
        assertThat(read.nodes().getFirst().body()).isInstanceOf(NodeBody.Unknown.class);
        assertThat(read.answers()).isEmpty();
    }

    @Test
    @DisplayName("the readable answers of a choice that cannot be read are offered, except where two have the same id")
    void readableAnswers() {
        final DialogDocument read = decode(JSON.readTree("{\"cast\":[{\"id\":\"you\",\"who\":{\"player\":true}}],"
                + "\"nodes\":[{\"id\":\"ask\",\"kind\":\"choice\",\"choice\":{\"answers\":[{\"id\":\"A b\"},"
                + "{\"id\":\"yes\",\"once\":true},{\"id\":\"no\"},{\"id\":\"twice\"},{\"id\":\"late\"},"
                + "{\"id\":\"twice\",\"effects\":5},7,{\"text\":{}}]}},"
                + "{\"id\":\"new\",\"kind\":\"choose\",\"choice\":{\"answers\":[{\"id\":\"yes\"}]}}]}"))
                .result().orElseThrow();

        assertThat(read.answers()).extracting(answer -> answer.choice() + "/" + answer.answer().id())
                .containsExactly("ask/yes", "ask/no", "ask/late");
        assertThat(read.answers().getFirst().text().speaker()).contains("you");
    }

    @Test
    @DisplayName("participants nobody can read come back at their places, and the others are read")
    void unreadParticipants() {
        final JsonNode stored = JSON.readTree("{\"key\":\"\",\"nodes\":[],\"cast\":["
                + "{\"id\":\"a\",\"who\":{}},{\"id\":\"b\",\"who\":{\"player\":true}},"
                + "{\"id\":\"c\",\"who\":{\"extra\":\"\"},\"later\":[null]},{\"id\":\"d\"},"
                + "{\"id\":\"e\",\"who\":{\"extra\":\"Guard\"}},"
                + "{\"id\":\"f\",\"who\":{\"extra\":\"Guard\",\"player\":true}}]}");

        final DialogDocument read = decode(stored).result().orElseThrow();

        assertThat(read.cast()).extracting(Participant::id).containsExactly("b", "e");
        assertThat(read.unread()).extracting(UnreadParticipant::id).containsExactly("a", "c", "d", "f");
        assertThat(DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, read).result()).contains(stored);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"kind\":\"end\"", "\"kind\":\"sing\"", "\"kind\":\"line\",\"line\":null"})
    @DisplayName("a name, a place or a note that is null is read as missing, comes back, and gives way to a value")
    void nullFields(@NotNull final String body) {
        final JsonNode stored = JSON.readTree("{\"key\":\"\",\"note\":null,\"cast\":[],\"nodes\":[{\"id\":\"a\","
                + "\"in\":null,\"name\":null," + body + "}]}");

        final DialogDocument read = decode(stored).result().orElseThrow();

        assertThat(DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, read).result()).contains(stored);
        final DialogNode node = read.nodes().getFirst();
        assertThat(node.in()).isEmpty();
        assertThat(node.name()).isEmpty();
        final DialogDocument moved = new DialogDocument("", Optional.of("Here"), List.of(), List.of(),
                List.of(node.within(new Within("b", "then", Map.of()))), read.unknown());
        final JsonNode written = DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, moved).result().orElseThrow();
        assertThat(written.at("/note").stringValue()).isEqualTo("Here");
        assertThat(written.at("/nodes/0/in/node").stringValue()).isEqualTo("b");
    }

    @NotNull
    private static JsonNode choice(@NotNull final String node, @NotNull final String answer) {
        return JSON.readTree("{\"key\":\"\",\"cast\":[],\"nodes\":[{\"id\":\"" + node
                + "\",\"kind\":\"choice\",\"choice\":{\"answers\":[{\"id\":\"" + answer + "\"}]}}]}");
    }

    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("any mix of nodes keeps every node, its place, its order and its fields")
    void seededRoundTrip(final long seed) {
        final Random random = new Random(seed);
        final ObjectNode stored = JSON.createObjectNode().put("key", "k" + seed);
        stored.putArray("cast").addObject().put("id", "mira").put("later", seed).putObject("who").put("extra", "Mira");
        final ArrayNode nodes = stored.putArray("nodes");
        for (int index = 0; index < 60; index++) {
            final ObjectNode node = nodes.addObject().put("id", "n" + index);
            if (random.nextBoolean()) {
                // Any node, this one, a later one and one that is gone included.
                node.putObject("in").put("node", "n" + random.nextInt(70)).put("outcome", "then");
            }
            switch (random.nextInt(5)) {
                case 0 -> node.put("kind", "end");
                case 1 -> node.put("kind", "jump").put("target", "n" + random.nextInt(70));
                case 2 -> node.put("kind", "line").putObject("line").put("speaker", "mira");
                case 3 -> node.put("kind", "line").put("line", random.nextInt());
                default -> node.put("kind", "new" + random.nextInt(3)).putArray("data").add(random.nextLong());
            }
            if (random.nextInt(3) == 0) {
                node.put("extra" + random.nextInt(3), random.nextInt());
            }
        }

        final DialogDocument read = decode(stored).result().orElseThrow();

        assertThat(DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, read).result()).contains(stored);
    }

    @NotNull
    private static LongStream seeds() {
        return Seeds.of(20, LongStream.rangeClosed(1, 500).toArray());
    }

    @NotNull
    private static DataResult<DialogDocument> decode(@NotNull final JsonNode stored) {
        return DialogDocument.CODEC.parse(JsonNodeOps.INSTANCE, stored);
    }
}
