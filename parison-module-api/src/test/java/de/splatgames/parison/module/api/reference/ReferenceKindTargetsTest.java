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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the target types of a reference kind and the form of a target that names an element.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReferenceKindTargetsTest {

    /**
     * The owner of the kinds in the tests.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * A document type a kind may target.
     */
    private static final DocumentType<Notes> MAP = DocumentType.of(ModuleId.of("acme.maps"), "map", Notes.class);

    @Test
    @DisplayName("records target types on a copy that stays equal to the kind")
    void recordsTargetTypes() {
        final ReferenceKind home = ReferenceKind.of(NPC, "home", LocalizedText.of("Home"));
        final ReferenceKind targeted = home.targets(MAP);

        assertThat(home.targetTypes()).isEmpty();
        assertThat(targeted.targetTypes()).containsExactly(MAP);
        assertThat(targeted).isEqualTo(home).hasSameHashCodeAs(home);
        assertThat(targeted.id()).isEqualTo(home.id());
    }

    @Test
    @DisplayName("refuses no target, a repeated target and null")
    void refusesBadTargets() {
        final ReferenceKind home = ReferenceKind.of(NPC, "home", LocalizedText.of("Home"));

        assertThatThrownBy(home::targets).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> home.targets(MAP, MAP)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> home.targets((DocumentType<?>[]) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> home.targets(MAP, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("splits a target into its document and an optional element")
    void splitsTargets() {
        assertThat(ReferenceKind.documentOf("019a")).isEqualTo("019a");
        assertThat(ReferenceKind.elementOf("019a")).isEmpty();
        assertThat(ReferenceKind.documentOf("019a#spawn-1")).isEqualTo("019a");
        assertThat(ReferenceKind.elementOf("019a#spawn-1")).contains("spawn-1");
        assertThatThrownBy(() -> ReferenceKind.documentOf(null)).isInstanceOf(NullPointerException.class);
    }
}
