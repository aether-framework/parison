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
package de.splatgames.parison.translation.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.translation.api.speaker.Speaker;
import java.util.Optional;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests of {@link SpeakerRef} and {@link Speaker}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpeakerRefTest {

    @Test
    @DisplayName("a speaker reference is stored as {\"speaker\": {\"document\": id}} and read back")
    void storedForm() {
        final SpeakerRef ref = SpeakerRef.of("char-1");
        final JsonNode encoded = SpeakerRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, ref).result().orElseThrow();

        assertThat(encoded.toString()).isEqualTo("{\"speaker\":{\"document\":\"char-1\"}}");
        assertThat(SpeakerRef.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(ref);
        assertThat(ref.speaker()).isEqualTo(DocumentRef.of("char-1"));
        assertThat(ref.toString()).isEqualTo("char-1");
    }

    @Test
    @DisplayName("the index finds a speaker reference as a speaker and as a document, so imports move it along")
    void indexedWithBothMarks() {
        final JsonNode encoded = SpeakerRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, SpeakerRef.of("char-1"))
                .result().orElseThrow();

        assertThat(References.find(SpeakerRef.CODEC, encoded).result().orElseThrow())
                .extracting(FoundReference::kind, FoundReference::target, FoundReference::path)
                .containsExactlyInAnyOrder(
                        Tuple.tuple("core.translation/speaker", "char-1", ""),
                        Tuple.tuple(ReferenceKind.DOCUMENT.id(), "char-1", "/speaker"));
    }

    @Test
    @DisplayName("a reference refuses null and a broken stored form")
    void refusesBadInput() {
        assertThatThrownBy(() -> new SpeakerRef(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> SpeakerRef.of(null)).isInstanceOf(NullPointerException.class);
        assertThat(SpeakerRef.CODEC.parse(JsonNodeOps.INSTANCE, JsonNodeOps.INSTANCE.createString("char-1"))
                .isError()).isTrue();
    }

    @Test
    @DisplayName("a speaker has a name of 1 to 100 characters and an optional portrait")
    void speakers() {
        final Speaker mira = new Speaker("Mira", Optional.empty());

        assertThat(mira.name()).isEqualTo("Mira");
        assertThatThrownBy(() -> new Speaker("", Optional.empty())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Speaker("x".repeat(Speaker.MAX_NAME_LENGTH + 1), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Speaker("Mira", null)).isInstanceOf(NullPointerException.class);
    }
}
