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

package de.splatgames.parison.npc.api.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the description of a character aspect: its schema, default data, start data and inheritance flag, and that
 * the default data a contributor gives can neither break the schema nor be changed from outside.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterAspectTest {

    /**
     * The aspect's payload type.
     */
    private static final PayloadType MOOD = PayloadType.of(ModuleId.of("acme.moods"), "mood");

    /**
     * Makes JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    @Test
    @DisplayName("a plain aspect is inherited, has no schema and starts empty")
    void plain() {
        final CharacterAspect aspect = CharacterAspect.of(MOOD, LocalizedText.of("Mood"));

        assertThat(aspect.inheritable()).isTrue();
        assertThat(aspect.schema()).isEmpty();
        assertThat(aspect.startData()).isEqualTo(NODES.objectNode());
        assertThat(aspect.asNotInherited().inheritable()).isFalse();
    }

    @Test
    @DisplayName("without default data an aspect starts with its schema's field defaults")
    void startsWithFieldDefaults() {
        final CharacterAspect aspect = CharacterAspect.of(MOOD, LocalizedText.of("Mood", Map.of("de", "Laune")))
                .withSchema(FieldSchema.of(Field.of("level", LocalizedText.of("Level"), FieldType.INT)
                        .withDefault(NODES.numberNode(3)), Field.of("note", LocalizedText.of("Note"),
                        FieldType.TEXT)));

        assertThat(aspect.startData()).isEqualTo(NODES.objectNode().put("level", 3));
        final ObjectNode described = aspect.describe();
        assertThat(described.get("type").asString()).isEqualTo(MOOD.id());
        assertThat(described.get("title").get("de").asString()).isEqualTo("Laune");
        assertThat(described.get("inheritable").asBoolean()).isTrue();
        assertThat(described.has("schema")).isTrue();
        assertThat(described.get("start")).isEqualTo(aspect.startData());
        assertThat(described.get("version").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("an aspect states its payload's current data version, keeps it through every change and describes it")
    void version() {
        final CharacterAspect aspect = CharacterAspect.of(MOOD, new DataVersion(3), LocalizedText.of("Mood"))
                .withSchema(FieldSchema.of(Field.of("level", LocalizedText.of("Level"), FieldType.INT)))
                .withDefault(NODES.objectNode().put("level", 2))
                .asNotInherited();

        assertThat(CharacterAspect.of(MOOD, LocalizedText.of("Mood")).version()).isEqualTo(new DataVersion(1));
        assertThat(aspect.version()).isEqualTo(new DataVersion(3));
        assertThat(aspect.describe().get("version").asInt()).isEqualTo(3);
        assertThat(CharacterAspect.of(MOOD, LocalizedText.of("Mood")).withVersion(new DataVersion(4)).version())
                .isEqualTo(new DataVersion(4));
        assertThatThrownBy(() -> CharacterAspect.of(MOOD, new DataVersion(0), LocalizedText.of("Mood")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("default data is copied in and out, so nobody changes it afterwards")
    void defaultIsCopied() {
        final ObjectNode given = NODES.objectNode().put("level", 1);
        final CharacterAspect aspect = CharacterAspect.of(MOOD, LocalizedText.of("Mood")).withDefault(given);
        given.put("level", 9);
        ((ObjectNode) aspect.startData()).put("level", 7);
        aspect.defaultData().ifPresent(data -> ((ObjectNode) data).put("level", 5));

        assertThat(aspect.startData().get("level").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("default data that is not an object or breaks the schema is refused")
    void refusesBadDefaults() {
        final CharacterAspect aspect = CharacterAspect.of(MOOD, LocalizedText.of("Mood"))
                .withSchema(FieldSchema.of(Field.of("level", LocalizedText.of("Level"), FieldType.INT)));
        final JsonNode text = NODES.stringNode("x");

        assertThatThrownBy(() -> aspect.withDefault(text)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> aspect.withDefault(NODES.objectNode().put("level", "high")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
