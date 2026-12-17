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
package de.splatgames.parison.module.api.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.prompt.PromptRef;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the values of resources and prompts: {@link ResourceUri}, {@link ResourceRef}, {@link ResourceContent},
 * {@link PromptRef} and {@link PromptMessages}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ResourceTest {

    /**
     * The module of the tests.
     */
    private static final ModuleId MODULE = ModuleId.of("core.translation");

    @Test
    @DisplayName("builds the two address forms and refuses any other")
    void addresses() {
        assertThat(ResourceUri.document("p1", "d1").value()).isEqualTo("parison://projects/p1/documents/d1");
        assertThat(ResourceUri.module("p1", MODULE, "tables/t1.csv"))
                .hasToString("parison://projects/p1/modules/core.translation/tables/t1.csv");
        assertThatThrownBy(() -> new ResourceUri("https://example.com/x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ResourceUri("parison://projects/p1/other/x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ResourceUri.document("p 1", "d1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a reference lists its template's variables and refuses bad templates and media types")
    void references() {
        final ResourceRef ref = ResourceRef.of(MODULE, "table_csv", "tables/{table}/{language}.csv", "text/csv");

        assertThat(ref.variables()).containsExactly("table", "language");
        assertThat(ref.id()).isEqualTo("core.translation.table_csv");
        assertThatThrownBy(() -> ResourceRef.of(MODULE, "x", "/tables", "text/csv"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ResourceRef.of(MODULE, "x", "tables/{Table}", "text/csv"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ResourceRef.of(MODULE, "x", "tables", "csv"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("content is text or copied bytes, compared by value")
    void content() {
        final byte[] bytes = "abc".getBytes(StandardCharsets.UTF_8);
        final ResourceContent content = ResourceContent.bytes(bytes, "application/octet-stream");
        bytes[0] = 'x';

        assertThat(content.bytes()).containsExactly('a', 'b', 'c');
        assertThat(content.text()).isNull();
        assertThat(content).isEqualTo(ResourceContent.bytes("abc".getBytes(StandardCharsets.UTF_8),
                "application/octet-stream")).hasToString("ResourceContent[application/octet-stream, 3 bytes]");
        assertThat(ResourceContent.text("a,b", "text/csv")).hasToString("ResourceContent[text/csv, 3 characters]");
    }

    @Test
    @DisplayName("prompt messages grow by copy, and a message is a text or a resource")
    void promptMessages() {
        final PromptMessages first = PromptMessages.user("Review.");
        final PromptMessages more = first.assistant("Which language?").andUser("Japanese.")
                .resource(ResourceUri.document("p1", "d1"));

        assertThat(first.messages()).hasSize(1);
        assertThat(more.messages()).extracting(PromptMessage::role).containsExactly(PromptMessage.Role.USER,
                PromptMessage.Role.ASSISTANT, PromptMessage.Role.USER, PromptMessage.Role.USER);
        assertThat(more).hasToString("PromptMessages[4 messages]");
        assertThatThrownBy(() -> new PromptMessage(PromptMessage.Role.USER, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PromptRef.of(MODULE, "Review", 1, Record.class))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
