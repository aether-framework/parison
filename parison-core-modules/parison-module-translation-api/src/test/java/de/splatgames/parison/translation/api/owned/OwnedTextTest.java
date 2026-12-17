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

package de.splatgames.parison.translation.api.owned;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks how requests for module-owned texts are put together.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextTest {

    @Test
    @DisplayName("naming the table changes nothing else of a request")
    void namesTheTable() {
        final OwnedText.Slot slot = new OwnedText.Slot("line.a.text", Optional.of("Hello"), Optional.of(""));
        final OwnedText request = OwnedText.write(DocumentRef.of("01a2751f-17a6-75c9-9f67-391207dcaf6d"),
                ModuleId.of("test.scenes"), "scene", List.of(slot));

        final OwnedText named = request.inTable("Scenes");

        assertThat(request.tableName()).isEmpty();
        assertThat(named.tableName()).contains("Scenes");
        assertThat(named).usingRecursiveComparison().ignoringFields("tableName").isEqualTo(request);
    }
}
