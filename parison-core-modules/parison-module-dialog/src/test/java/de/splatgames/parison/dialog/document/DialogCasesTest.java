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

import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the list of conversations that the server accepts and refuses. The browser's check reads the same file
 * ({@code dialog-cases.json}), so the two cannot drift apart: a conversation the browser calls fine but the server
 * refuses would stay unsaved, and the other way round the person would be stopped for nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogCasesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Lists the cases.
     *
     * @return each case with its name, its conversation and whether the server accepts it
     * @throws IOException if the file cannot be read
     */
    @NotNull
    static Stream<JsonNode> cases() throws IOException {
        try (InputStream stream = Objects.requireNonNull(
                DialogCasesTest.class.getResourceAsStream("/dialog-cases.json"))) {
            return JSON.readTree(stream).valueStream().toList().stream();
        }
    }

    @ParameterizedTest(name = "case {index}")
    @MethodSource("cases")
    @DisplayName("the codec accepts exactly the conversations the list says")
    void codecAgrees(@NotNull final JsonNode each) {
        final var result = DialogDocument.CODEC.parse(JsonNodeOps.INSTANCE, each.get("dialog"));

        assertThat(result.result().isPresent()).as(each.get("name").stringValue())
                .isEqualTo(each.get("accepted").asBoolean());
    }
}
