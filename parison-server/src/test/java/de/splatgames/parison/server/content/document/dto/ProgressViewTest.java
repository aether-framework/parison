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

package de.splatgames.parison.server.content.document.dto;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests how a progress facet looks in a response.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProgressViewTest {

    /**
     * Writes the responses the way the server does, with its defaults.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("a facet without breakdown serializes exactly as before")
    void leavesOutAbsentBreakdown() {
        final DocumentViews.Progress view = DocumentViews.Progress.of(ProgressFacet.language("ja", 298, 340));

        assertThat(MAPPER.writeValueAsString(view))
                .isEqualTo("{\"kind\":\"LANGUAGE\",\"id\":\"ja\",\"done\":298,\"total\":340}");
    }

    @Test
    @DisplayName("a facet with a breakdown lists the states with items, most urgent first")
    void writesBreakdown() {
        final DocumentViews.Progress view = DocumentViews.Progress.of(ProgressFacet.language("de",
                Map.of(ProgressState.DONE, 280, ProgressState.ATTENTION, 8, ProgressState.MISSING, 52)));

        assertThat(MAPPER.writeValueAsString(view)).isEqualTo("{\"kind\":\"LANGUAGE\",\"id\":\"de\",\"done\":280,"
                + "\"total\":340,\"breakdown\":{\"MISSING\":52,\"ATTENTION\":8,\"DONE\":280}}");
    }
}
