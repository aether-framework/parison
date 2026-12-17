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

import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the stored form of document progress.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentProgressTest {

    @Test
    @DisplayName("writes facets as a compact JSON array in their order and reads them back")
    void roundTrips() {
        final List<ProgressFacet> facets = List.of(ProgressFacet.language("ja", 298, 340),
                ProgressFacet.of("dialogue \"lines\"", 0, 0));

        final String stored = DocumentProgress.write(facets);

        assertThat(stored).isEqualTo("[{\"kind\":\"LANGUAGE\",\"id\":\"ja\",\"done\":298,\"total\":340},"
                + "{\"kind\":\"PLAIN\",\"id\":\"dialogue \\\"lines\\\"\",\"done\":0,\"total\":0}]");
        assertThat(DocumentProgress.read(stored)).hasValue(facets);
        assertThat(DocumentProgress.write(List.of())).isEqualTo(DocumentProgress.NONE);
        assertThat(DocumentProgress.read(DocumentProgress.NONE)).hasValue(List.of());
    }

    @Test
    @DisplayName("treats a stored form it cannot read as missing, so it is computed again")
    void rejectsUnreadableForms() {
        assertThat(DocumentProgress.read("not json")).isEmpty();
        assertThat(DocumentProgress.read("{}")).isEmpty();
        assertThat(DocumentProgress.read("[{\"kind\":\"COLOR\",\"id\":\"a\",\"done\":0,\"total\":1}]")).isEmpty();
        assertThat(DocumentProgress.read("[{\"kind\":\"PLAIN\",\"id\":\"a\",\"done\":2,\"total\":1}]")).isEmpty();
        assertThat(DocumentProgress.read("[{\"kind\":\"PLAIN\",\"id\":\"a\",\"done\":\"1\",\"total\":1}]"))
                .isEmpty();
        assertThat(DocumentProgress.read("[{\"kind\":\"PLAIN\",\"done\":0,\"total\":1}]")).isEmpty();
    }

    @Test
    @DisplayName("stores a breakdown next to the counts and reads it back")
    void roundTripsBreakdown() {
        final List<ProgressFacet> facets = List.of(ProgressFacet.language("de", Map.of(ProgressState.DONE, 3,
                ProgressState.MISSING, 2, ProgressState.PROBLEM, 1)));

        final String stored = DocumentProgress.write(facets);

        assertThat(stored).isEqualTo("[{\"kind\":\"LANGUAGE\",\"id\":\"de\",\"done\":3,\"total\":6,"
                + "\"breakdown\":{\"MISSING\":2,\"PROBLEM\":1,\"DONE\":3}}]");
        assertThat(DocumentProgress.read(stored)).hasValue(facets);
    }

    @Test
    @DisplayName("reads a facet stored before breakdowns existed as one without breakdown")
    void readsOldForm() {
        assertThat(DocumentProgress.read("[{\"kind\":\"PLAIN\",\"id\":\"a\",\"done\":1,\"total\":2}]"))
                .hasValue(List.of(ProgressFacet.of("a", 1, 2)));
    }

    @Test
    @DisplayName("treats a stored breakdown that is unknown, inconsistent or malformed as missing")
    void rejectsBadBreakdowns() {
        final String head = "[{\"kind\":\"PLAIN\",\"id\":\"a\",\"done\":1,\"total\":2,\"breakdown\":";
        assertThat(DocumentProgress.read(head + "{\"DONE\":1,\"MISSING\":1}}]")).isPresent();
        assertThat(DocumentProgress.read(head + "{\"DONE\":1,\"LOST\":1}}]")).isEmpty();
        assertThat(DocumentProgress.read(head + "{\"DONE\":1}}]")).isEmpty();
        assertThat(DocumentProgress.read(head + "{\"DONE\":\"1\",\"MISSING\":1}}]")).isEmpty();
        assertThat(DocumentProgress.read(head + "[1]}]")).isEmpty();
    }
}
