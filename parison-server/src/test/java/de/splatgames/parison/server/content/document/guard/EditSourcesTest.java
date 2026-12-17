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

package de.splatgames.parison.server.content.document.guard;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.write.EditSource;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that a document written by one module alone is that module's write, even when the work as a whole is
 * written by several modules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Edit sources")
final class EditSourcesTest {

    /**
     * Tests that a document's own source wins over the work's, and that other documents fall back to the work's.
     */
    @Test
    @DisplayName("a document written by one module is that module's write")
    void perDocument() {
        final EditSource translation = EditSource.of(ModuleId.of("core.translation"));
        final EditSource[] seen = EditSources.call(EditSource.direct(), Map.of("table", translation),
                () -> new EditSource[] {EditSources.current("table"), EditSources.current("character"),
                    EditSources.current()});
        assertThat(seen[0]).isEqualTo(translation);
        assertThat(seen[1]).isEqualTo(EditSource.direct());
        assertThat(seen[2]).isEqualTo(EditSource.direct());
        assertThat(EditSources.current("table")).isEqualTo(EditSource.direct());
    }

    /**
     * Tests that work binding only one source gives it for every document.
     */
    @Test
    @DisplayName("work of one module is that module's write in every document")
    void wholeWork() {
        final EditSource npc = EditSource.of(ModuleId.of("core.npc"));
        assertThat(EditSources.call(npc, () -> EditSources.current("any"))).isEqualTo(npc);
    }
}
