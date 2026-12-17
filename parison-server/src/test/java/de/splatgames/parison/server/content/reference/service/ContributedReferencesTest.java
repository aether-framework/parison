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


package de.splatgames.parison.server.content.reference.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.server.content.reference.signs.SignModule;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests how a document's pieces are handed to its type's finder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContributedReferencesTest {

    @Test
    @DisplayName("the contributions are collected once for all pieces of a document")
    void collectsOnce() {
        final AtomicInteger collected = new AtomicInteger();
        final ContributedReferences references = new ContributedReferences(walls(), failures -> {
            collected.incrementAndGet();
            return Extensions.from(List.of());
        });
        final JsonNode row = JsonMapper.shared().readTree("{\"arms\": [\"north\"]}");

        assertThat(references.of(ReferenceIndex.HEAD, JsonMapper.shared().readTree("{\"title\": \"\"}"))).isEmpty();
        for (int part = 0; part < 50; part++) {
            assertThat(references.of("rows/" + part, row)).extracting(FoundReference::target).containsExactly("north");
        }

        assertThat(collected).hasValue(1);
        assertThat(references.failed()).isFalse();
    }

    /**
     * Returns the fixture type stored in parts.
     *
     * @return its definition
     */
    @NotNull
    private static DocumentDefinition<?> walls() {
        return ModuleDefinition.of(new SignModule()).documents().stream()
                .filter(document -> document.type().equals(SignModule.WALLS)).findFirst().orElseThrow();
    }
}
