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

package de.splatgames.parison.module.api.work;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the breakdown by {@link ProgressState} of a {@link ProgressFacet}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProgressBreakdownTest {

    @Test
    @DisplayName("a facet made from a breakdown derives done and total from it")
    void derivesCounts() {
        final ProgressFacet facet = ProgressFacet.language("de", Map.of(ProgressState.DONE, 280,
                ProgressState.IN_PROGRESS, 12, ProgressState.MISSING, 48));

        assertThat(facet.done()).isEqualTo(280);
        assertThat(facet.total()).isEqualTo(340);
        assertThat(facet.kind()).isEqualTo(ProgressFacet.Kind.LANGUAGE);
        assertThat(facet.hasBreakdown()).isTrue();
        assertThat(facet.count(ProgressState.IN_PROGRESS)).isEqualTo(12);
        assertThat(facet.count(ProgressState.PROBLEM)).isZero();
    }

    @Test
    @DisplayName("keeps the breakdown in the order of the states and drops zero counts")
    void normalizesBreakdown() {
        final Map<ProgressState, Integer> counts = new HashMap<>();
        counts.put(ProgressState.DONE, 1);
        counts.put(ProgressState.MISSING, 2);
        counts.put(ProgressState.PROBLEM, 0);

        final ProgressFacet facet = ProgressFacet.of("lines", counts);

        assertThat(facet.breakdown()).containsExactly(Map.entry(ProgressState.MISSING, 2),
                Map.entry(ProgressState.DONE, 1));
        assertThatThrownBy(() -> facet.breakdown().put(ProgressState.DONE, 5))
                .isInstanceOf(UnsupportedOperationException.class);
        counts.put(ProgressState.DONE, 100);
        assertThat(facet.count(ProgressState.DONE)).isEqualTo(1);
    }

    @Test
    @DisplayName("an empty or all-zero breakdown means no breakdown, and the old forms have none")
    void emptyMeansNone() {
        assertThat(ProgressFacet.of("lines", 2, 5).hasBreakdown()).isFalse();
        assertThat(ProgressFacet.of("lines", 2, 5).breakdown()).isEmpty();
        assertThat(ProgressFacet.of("lines", Map.of()).total()).isZero();
        assertThat(ProgressFacet.of("lines", Map.of(ProgressState.DONE, 0)).hasBreakdown()).isFalse();
        assertThat(ProgressFacet.language("ja", 298, 340))
                .isEqualTo(new ProgressFacet(ProgressFacet.Kind.LANGUAGE, "ja", 298, 340, Map.of()));
    }

    @Test
    @DisplayName("rejects a breakdown that does not add up to total")
    void rejectsWrongSum() {
        assertThatThrownBy(() -> new ProgressFacet(ProgressFacet.Kind.PLAIN, "lines", 2, 10,
                Map.of(ProgressState.DONE, 2, ProgressState.MISSING, 7)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The progress facet lines has a breakdown of 9 items, but 10 in total; the counts of all "
                        + "states must add up to the total");
    }

    @Test
    @DisplayName("rejects a breakdown whose DONE count disagrees with done")
    void rejectsWrongDone() {
        assertThatThrownBy(() -> new ProgressFacet(ProgressFacet.Kind.PLAIN, "lines", 3, 10,
                Map.of(ProgressState.DONE, 2, ProgressState.MISSING, 8)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The progress facet lines has 3 done, but its breakdown counts 2 as DONE; the two must "
                        + "be equal");
        assertThatThrownBy(() -> new ProgressFacet(ProgressFacet.Kind.PLAIN, "lines", 1, 10,
                Map.of(ProgressState.MISSING, 10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has 1 done, but its breakdown counts 0 as DONE");
    }

    @Test
    @DisplayName("rejects negative counts, null entries and an id that breaks its kind's rule")
    void rejectsBadInput() {
        assertThatThrownBy(() -> ProgressFacet.of("lines", Map.of(ProgressState.DONE, -1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The progress facet lines has a negative count (-1) for DONE; count from 0");
        assertThatThrownBy(() -> ProgressFacet.of("lines", null)).isInstanceOf(NullPointerException.class);
        final Map<ProgressState, Integer> nullCount = new HashMap<>();
        nullCount.put(ProgressState.DONE, null);
        assertThatThrownBy(() -> ProgressFacet.of("lines", nullCount)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ProgressFacet.language("not a tag", Map.of(ProgressState.DONE, 1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a well-formed BCP 47");
        assertThatThrownBy(() -> ProgressFacet.of("lines", Map.of(ProgressState.DONE, Integer.MAX_VALUE,
                ProgressState.MISSING, 1))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("counts more than");
    }

    @Test
    @DisplayName("a module's progress with breakdowns passes the contract checks")
    void passesProgressChecks() {
        final ModuleId id = ModuleId.of("acme.notes");
        final DocumentType<Notes> type = DocumentType.of(id, "notes", Notes.class);
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(id).version("1.0.0").requiresHost("^0.1").displayName("Notes");
            module.document(type)
                    .data(new DataVersion(1), TestBootstraps.schemas(type.typeReference(), 1))
                    .initial(Notes::empty)
                    .progress(notes -> List.of(ProgressFacet.of("lines", Map.of(
                            ProgressState.DONE, notes.lines().size(), ProgressState.MISSING, 1))));
        });
        final DocumentDefinition<Notes> notes = definition.document(type).orElseThrow();

        assertThat(notes.progressOf(new Notes(List.of("a", "b")))).containsExactly(
                ProgressFacet.of("lines", Map.of(ProgressState.DONE, 2, ProgressState.MISSING, 1)));
    }
}
