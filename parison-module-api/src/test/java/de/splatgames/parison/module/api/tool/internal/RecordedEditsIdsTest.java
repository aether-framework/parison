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

package de.splatgames.parison.module.api.tool.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.reference.DocumentRef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that the ids {@link RecordedEdits} gives created documents are stable ids, the only ids the modules accept.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordedEditsIdsTest {

    /**
     * Every document made through an action or a tool gets a stable id, and every one a different id.
     */
    @Test
    @DisplayName("createDocumentAs gives each new document its own version 7 stable id")
    void createdDocumentsGetStableIds() {
        final RecordedEdits edits = new RecordedEdits();
        final DocumentType<Notes> notes = DocumentType.of(ModuleId.of("test.notes"), "notes", Notes.class);

        final DocumentRef first = edits.createDocumentAs(notes, null, "One", JsonMapper.builder().build()
                .createObjectNode());
        final DocumentRef second = edits.createDocumentAs(notes, null, "Two", JsonMapper.builder().build()
                .createObjectNode());

        assertThat(StableIds.isValid(first.id())).as(first.id()).isTrue();
        assertThat(StableIds.isValid(second.id())).as(second.id()).isTrue();
        assertThat(first).isNotEqualTo(second);
    }
}
