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

package de.splatgames.parison.npc.character;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that every birthday the character editor stores for what a person types is one the server accepts. The
 * editor's tests read the same cases and prove that it stores exactly these values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypedBirthdaysTest {

    /**
     * Reads JSON text.
     */
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /**
     * Stores every case's birthday in a character and reads the character back.
     *
     * @throws IOException if the cases cannot be read
     */
    @Test
    @DisplayName("every birthday the editor stores passes the character's codec")
    void storedBirthdaysAreAccepted() throws IOException {
        int stored = 0;
        for (final JsonNode typed : cases()) {
            if (!typed.has("stored")) {
                continue;
            }
            stored++;
            assertThat(CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, character(typed.get("stored"))).result())
                    .as("typed %s", typed).isPresent();
        }
        assertThat(stored).isPositive();
    }

    /**
     * Shows that the codec refuses what the editor once stored, so the cases above prove something.
     */
    @Test
    @DisplayName("the codec refuses a birthday without a season")
    void emptyPeriodIsRefused() {
        final ObjectNode birthday = JSON.createObjectNode();
        birthday.put("period", "");
        birthday.put("day", 1);
        assertThat(CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, character(birthday)).result()).isEmpty();
    }

    /**
     * Builds a character with a birthday.
     *
     * @param birthday the stored birthday
     * @return the stored character
     */
    @NotNull
    private static JsonNode character(@NotNull final JsonNode birthday) {
        final ObjectNode root = JSON.createObjectNode();
        root.put("key", "mira");
        final ObjectNode social = root.putObject("values").putObject("social");
        social.put("romanceable", false);
        social.putArray("gifts");
        social.set("birthday", birthday);
        return root;
    }

    /**
     * Reads the cases.
     *
     * @return the cases
     * @throws IOException if they cannot be read
     */
    @NotNull
    private static JsonNode cases() throws IOException {
        try (InputStream in = TypedBirthdaysTest.class.getResourceAsStream("/social/typed-birthdays.json")) {
            return JSON.readTree(Objects.requireNonNull(in, "typed-birthdays.json"));
        }
    }
}
