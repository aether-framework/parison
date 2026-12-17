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
package de.splatgames.parison.module.api.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests what a view of the project's documents tells about the uses of a reference target.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ProjectDocuments uses")
final class ProjectDocumentsUsesTest {

    /**
     * A kind of reference to count.
     */
    private static final ReferenceKind TAGS = ReferenceKind.of(ModuleId.of("acme.maps"), "tag",
            LocalizedText.of("Tag"));

    /**
     * A type of document in the view.
     */
    private static final DocumentType<String> PINS = DocumentType.of(ModuleId.of("acme.maps"), "pins", String.class);

    /**
     * Creates the test.
     */
    ProjectDocumentsUsesTest() {
    }

    /**
     * Tests that a view without a counter cannot tell, and that one with a counter passes its answer on.
     */
    @Test
    @DisplayName("counts uses only where the project can")
    void countsUses() {
        final List<ProjectDocument<?>> documents = List.of(new ProjectDocument<>(PINS, "d1", "Pin", "north"));

        assertThat(ProjectDocuments.none().uses(TAGS, "red")).isEmpty();
        assertThat(ProjectDocuments.of(documents).uses(TAGS, "red")).isEmpty();
        final ProjectDocuments counted = ProjectDocuments.of(documents,
                (kind, target) -> kind.equals(TAGS) && target.equals("red") ? 3 : 0);
        assertThat(counted.uses(TAGS, "red")).isEqualTo(OptionalInt.of(3));
        assertThat(counted.uses(TAGS, "blue")).isEqualTo(OptionalInt.of(0));
        assertThat(counted.documents(PINS)).hasSize(1);
    }

    /**
     * Tests that a negative count is refused as a broken counter.
     */
    @Test
    @DisplayName("refuses a negative count")
    void refusesNegativeCounts() {
        assertThatThrownBy(() -> ProjectDocuments.of(List.of(), (kind, target) -> -1).uses(TAGS, "red"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
