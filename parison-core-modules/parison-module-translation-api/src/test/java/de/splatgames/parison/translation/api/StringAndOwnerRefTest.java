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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.References;
import org.assertj.core.groups.Tuple;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests of {@link StringRef}, {@link OwnerRef} and the reference kinds they belong to.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StringAndOwnerRefTest {

    /**
     * The stable id of an entry.
     */
    @NotNull
    private static final String ENTRY = StableIds.next();

    /**
     * A record of another module that stores a string.
     *
     * @param name the name
     */
    public record Named(@NotNull StringRef name) {
        /**
         * The derived codec.
         */
        @NotNull
        public static final Codec<Named> CODEC = RecordCodecs.derive(Named.class);
    }

    @Test
    @DisplayName("the string and speaker kinds belong to the translation module")
    void kinds() {
        assertThat(TranslationApi.STRING_KIND.id()).isEqualTo("core.translation/string");
        assertThat(TranslationApi.SPEAKER_KIND.id()).isEqualTo("core.translation/speaker");
    }

    @Test
    @DisplayName("a string reference is stored with its marks, read back, and parsed from its target")
    void stringReferences() {
        final Named named = new Named(StringRef.of("table-1", ENTRY));
        final JsonNode encoded = Named.CODEC.encodeStart(JsonNodeOps.INSTANCE, named).result().orElseThrow();

        assertThat(References.find(Named.CODEC, encoded).result().orElseThrow())
                .extracting(FoundReference::kind, FoundReference::target)
                .contains(Tuple.tuple("core.translation/string", "table-1#" + ENTRY));
        assertThat(Named.CODEC.parse(JsonNodeOps.INSTANCE, encoded).result()).contains(named);
        assertThat(StringRef.parse("table-1#" + ENTRY)).contains(named.name());
        assertThat(named.name().toString()).isEqualTo("table-1#" + ENTRY);
        assertThat(StringRef.parse("table-1#entry")).isEmpty();
        assertThat(StringRef.parse("table-1")).isEmpty();
        assertThatThrownBy(() -> StringRef.of("table-1", "entry")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StringRef.of("table#1", ENTRY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StringRef(null, ENTRY)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("an owner names a document, a dotted slot and the owning module")
    void owners() {
        final OwnerRef owner = OwnerRef.of("char-1", "values.name", ModuleId.of("core.npc"));

        assertThat(owner.document().id()).isEqualTo("char-1");
        assertThat(OwnerRef.isValidSlot("values.name")).isTrue();
        assertThat(OwnerRef.isValidSlot("Values")).isFalse();
        assertThat(OwnerRef.isValidSlot("a".repeat(OwnerRef.MAX_SLOT_LENGTH + 1))).isFalse();
        assertThatThrownBy(() -> OwnerRef.of("char-1", "", ModuleId.of("core.npc")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OwnerRef.of("char-1", "name", null)).isInstanceOf(NullPointerException.class);
    }
}
