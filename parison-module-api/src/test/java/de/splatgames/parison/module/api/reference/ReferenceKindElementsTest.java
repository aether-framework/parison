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

package de.splatgames.parison.module.api.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the element lists a reference kind declares for its target types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReferenceKindElementsTest {

    /**
     * The owner of the kinds in the tests.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * A document type a kind targets, whose lines are its elements.
     */
    private static final DocumentType<Notes> MAP = DocumentType.of(ModuleId.of("acme.maps"), "map", Notes.class);

    /**
     * A second document type a kind targets.
     */
    private static final DocumentType<Notes> CAST = DocumentType.of(ModuleId.of("acme.cast"), "cast", Notes.class);

    @Test
    @DisplayName("lists the element ids of a declared type and nothing for an undeclared one")
    void listsElements() {
        final ReferenceKind spot = ReferenceKind.of(NPC, "spot", LocalizedText.of("Spot")).targets(MAP, CAST)
                .elements(MAP, Notes::lines);
        final Notes notes = new Notes(List.of("well", "gate", "well"));

        assertThat(spot.elementIds(MAP, notes)).hasValueSatisfying(ids -> assertThat(ids)
                .containsExactly("well", "gate"));
        assertThat(spot.elementIds(CAST, notes)).isEmpty();
        assertThat(spot.listsElements(MAP)).isTrue();
        assertThat(spot.listsElements(CAST)).isFalse();
        assertThat(spot).isEqualTo(ReferenceKind.of(NPC, "spot", LocalizedText.of("Spot")));
    }

    @Test
    @DisplayName("keeps element lists of the types that stay targets and drops the others")
    void targetsKeepElements() {
        final ReferenceKind spot = ReferenceKind.of(NPC, "spot", LocalizedText.of("Spot")).targets(MAP, CAST)
                .elements(MAP, Notes::lines).elements(CAST, Notes::lines);

        final ReferenceKind narrowed = spot.targets(CAST);

        assertThat(narrowed.listsElements(MAP)).isFalse();
        assertThat(narrowed.listsElements(CAST)).isTrue();
    }

    @Test
    @DisplayName("refuses an element list for a type it does not target, a second list and nulls")
    void refusesBadLists() {
        final ReferenceKind spot = ReferenceKind.of(NPC, "spot", LocalizedText.of("Spot")).targets(MAP);
        final ReferenceKind listed = spot.elements(MAP, Notes::lines);

        assertThatThrownBy(() -> spot.elements(CAST, Notes::lines)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> listed.elements(MAP, Notes::lines)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> spot.elements(null, Notes::lines)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> spot.elements(MAP, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ReferenceKind.of(NPC, "x", LocalizedText.of("X")).elements(MAP, Notes::lines))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("refuses a list function that returns null or a null id")
    void refusesNullIds() {
        final ReferenceKind none = ReferenceKind.of(NPC, "spot", LocalizedText.of("Spot")).targets(MAP)
                .elements(MAP, notes -> null);
        final ReferenceKind holes = ReferenceKind.of(NPC, "hole", LocalizedText.of("Hole")).targets(MAP)
                .elements(MAP, notes -> java.util.Arrays.asList("a", null));

        assertThatThrownBy(() -> none.elementIds(MAP, Notes.empty())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> holes.elementIds(MAP, Notes.empty())).isInstanceOf(NullPointerException.class);
    }
}
