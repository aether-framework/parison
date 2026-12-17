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

package de.splatgames.parison.server.content.document.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkScope;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the stored form of a document's open work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentWorkTest {

    @Test
    @DisplayName("writes counts compactly, with a scope only where there is one, and reads them back")
    void roundTrips() {
        final List<WorkCount> counts = List.of(WorkCount.of("unplaced-spawns", 2),
                WorkCount.of("lines-to-record", WorkScope.language("ja"), 7));

        final String stored = DocumentWork.write(counts);

        assertThat(stored).isEqualTo("[{\"queue\":\"unplaced-spawns\",\"count\":2},{\"queue\":\"lines-to-record\","
                + "\"scope\":{\"kind\":\"LANGUAGE\",\"id\":\"ja\"},\"count\":7}]");
        assertThat(DocumentWork.read(stored)).hasValue(counts);
        assertThat(DocumentWork.write(List.of())).isEqualTo(DocumentWork.NONE);
        assertThat(DocumentWork.read(DocumentWork.NONE)).hasValue(List.of());
    }

    @Test
    @DisplayName("an unreadable stored form reads as missing, so it is computed anew")
    void rejectsBrokenForms() {
        assertThat(DocumentWork.read("not json")).isEmpty();
        assertThat(DocumentWork.read("{}")).isEmpty();
        assertThat(DocumentWork.read("[{\"count\":1}]")).isEmpty();
        assertThat(DocumentWork.read("[{\"queue\":\"a\",\"count\":\"1\"}]")).isEmpty();
        assertThat(DocumentWork.read("[{\"queue\":\"a\",\"count\":-1}]")).isEmpty();
        assertThat(DocumentWork.read("[{\"queue\":\"a\",\"count\":1,\"scope\":{\"kind\":\"COLOR\",\"id\":\"x\"}}]"))
                .isEmpty();
        assertThat(DocumentWork.read("[{\"queue\":\"a\",\"count\":1,\"scope\":{\"kind\":\"LANGUAGE\",\"id\":"
                + "\"not a tag\"}}]")).isEmpty();
        assertThat(DocumentWork.read("[{\"queue\":\"a\",\"count\":1,\"scope\":{\"id\":\"x\"}}]")).isEmpty();
    }
}
