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

package de.splatgames.parison.module.api.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.parison.module.api.ModuleId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the name rules and the ids of {@link DocumentType}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentTypeTest {

    /**
     * The module of the document types in the tests.
     */
    private static final ModuleId MODULE = ModuleId.of("core.translation");

    @Test
    @DisplayName("forms its id and type reference from module and name")
    void formsIdAndTypeReference() {
        final DocumentType<String> type = DocumentType.of(MODULE, "table", String.class);

        assertThat(type.id()).isEqualTo("core.translation:table");
        assertThat(type.typeReference()).isEqualTo(new TypeReference("core.translation:table"));
        assertThat(type).hasToString("core.translation:table");
        assertThat(type).isEqualTo(DocumentType.of(MODULE, "table", String.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Table", "two.parts", "-table", "table-", "9table", "ta--ble", "ta ble"})
    @DisplayName("rejects names that break the segment rules")
    void rejectsInvalidNames(@NotNull final String name) {
        assertThatThrownBy(() -> DocumentType.of(MODULE, name, String.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid document type name \"" + name + "\": use lower-case letters a-z, digits and "
                        + "single inner hyphens, starting with a letter");
    }

    @Test
    @DisplayName("accepts a name of the maximum length and rejects a longer one")
    void enforcesMaximumLength() {
        assertThat(DocumentType.of(MODULE, "a".repeat(64), String.class).name()).hasSize(64);
        assertThatThrownBy(() -> DocumentType.of(MODULE, "a".repeat(65), String.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageEndingWith("the name is 65 characters long, the maximum is 64");
    }

    @Test
    @DisplayName("rejects null components")
    void rejectsNull() {
        assertThatThrownBy(() -> DocumentType.of(null, "table", String.class)).hasMessage("module");
        assertThatThrownBy(() -> DocumentType.of(MODULE, null, String.class)).hasMessage("name");
        assertThatThrownBy(() -> DocumentType.of(MODULE, "table", null)).hasMessage("valueType");
    }
}
