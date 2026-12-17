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

import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.api.document.DialogAnswer;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks what other modules read of a conversation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogReadingTest {

    private static final String CAST = "[{\"id\":\"bram\",\"who\":{\"extra\":\"Bram\"}},"
            + "{\"id\":\"me\",\"who\":{\"player\":true}},{\"id\":\"mira\",\"who\":{\"extra\":\"Mira\"}}]";

    private static final String KNOWN_LINE = "{\"id\":\"l1\",\"kind\":\"line\",\"line\":{\"speaker\":\"mira\"}}";

    private static final String KNOWN_CHOICE = "{\"id\":\"c1\",\"kind\":\"choice\",\"choice\":{\"answers\":["
            + "{\"id\":\"yes\"},{\"id\":\"no\"}]}}";

    /**
     * Nodes that say and offer nothing anybody can read here.
     */
    private static final List<String> OTHERS = List.of("\"kind\":\"sing\",\"line\":{\"speaker\":\"bram\"}",
            "\"kind\":\"contributed\",\"payload\":{\"$payload\":\"acme.songs:song\",\"version\":1,"
                    + "\"data\":{}}",
            "\"kind\":\"choice\",\"choice\":7", "\"kind\":\"line\",\"line\":{}",
            "\"kind\":\"jump\",\"target\":\"gone\"",
            "\"kind\":\"end\"");

    @Test
    @DisplayName("an answer names its choice and the place of its text, which the player says")
    void answers() {
        final Dialog dialog = dialog(List.of(KNOWN_LINE, KNOWN_CHOICE));

        assertThat(dialog.speakers()).extracting(Participant::id).containsExactly("mira");
        assertThat(dialog.answers()).extracting(Object::toString)
                .containsExactly("DialogAnswer[c1.yes]", "DialogAnswer[c1.no]");
        final TextSlot text = dialog.answers().getFirst().text();
        assertThat(text.name()).isEqualTo("n.c1.a.yes");
        assertThat(text.speaker()).contains("me");
    }

    @Test
    @DisplayName("the longest ids and text names still fit into the name of a text")
    void longestNamesFit() {
        final String id = "a".repeat(36);
        for (final String name : List.of(TextNames.ofLine(id), TextNames.ofAnswer(id, id),
                TextNames.ofAdded(id, "a".repeat(39)))) {
            assertThat(TextSlot.builder(name).build().name()).isEqualTo(name);
        }
    }

    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("nodes of kinds nobody knows, put anywhere between, change no answer and no speaker")
    void unknownKindsChangeNothing(final long seed) {
        final Random random = new Random(seed);
        final List<String> nodes = new ArrayList<>(List.of(KNOWN_LINE, KNOWN_CHOICE));
        for (int index = 0; index < 1 + random.nextInt(20); index++) {
            nodes.add(random.nextInt(nodes.size() + 1),
                    "{\"id\":\"x" + index + "\"," + OTHERS.get(random.nextInt(OTHERS.size())) + "}");
        }

        final Dialog dialog = dialog(nodes);

        assertThat(dialog.speakers()).extracting(Participant::id).containsExactly("mira");
        assertThat(dialog.answers()).extracting(DialogAnswer::toString)
                .containsExactly("DialogAnswer[c1.yes]", "DialogAnswer[c1.no]");
        assertThat(dialog.cast()).hasSize(3);
    }

    @NotNull
    private static LongStream seeds() {
        return Seeds.of(20, LongStream.rangeClosed(1, 500).toArray());
    }

    @NotNull
    private static Dialog dialog(@NotNull final List<String> nodes) {
        return DialogDocument.CODEC.parse(JsonNodeOps.INSTANCE, JsonMapper.builder().build().readTree(
                "{\"key\":\"hello\",\"cast\":" + CAST + ",\"nodes\":[" + String.join(",", nodes) + "]}"))
                .result().orElseThrow();
    }
}
