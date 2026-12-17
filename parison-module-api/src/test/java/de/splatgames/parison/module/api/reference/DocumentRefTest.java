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

package de.splatgames.parison.module.api.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests references to documents and their kind.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentRefTest {

    @Test
    @DisplayName("a record's document reference encodes as a map and is found with the core's document kind")
    void foundInRecords() {
        final JsonNode encoded = RecordCodecs.derive(Map.class).encodeStart(JsonNodeOps.INSTANCE,
                new Map(Optional.of(DocumentRef.of("tileset-1")))).getOrThrow(IllegalStateException::new);

        assertThat(encoded.toString()).isEqualTo("{\"tileset\":{\"document\":\"tileset-1\"}}");
        assertThat(References.find(RecordCodecs.derive(Map.class), encoded).getOrThrow(IllegalStateException::new))
                .isEqualTo(List.of(new FoundReference("document", "tileset-1", null, "/tileset")));
        assertThat(ReferenceKind.DOCUMENT.id()).isEqualTo("document");
    }

    @Test
    @DisplayName("refuses a blank id and decodes only a map with a text id")
    void validates() {
        assertThatThrownBy(() -> DocumentRef.of(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DocumentRef.of("x".repeat(256))).isInstanceOf(IllegalArgumentException.class);
        assertThat(DocumentRef.CODEC.parse(JsonNodeOps.INSTANCE, JsonNodeOps.INSTANCE.createString("x")).isError())
                .isTrue();
        assertThat(DocumentRef.CODEC.parse(JsonNodeOps.INSTANCE, JsonNodeOps.INSTANCE.emptyMap()).isError())
                .isTrue();
    }

    /**
     * A record that names a tileset.
     *
     * @param tileset the tileset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Map(@NotNull Optional<DocumentRef> tileset) {
    }
}
