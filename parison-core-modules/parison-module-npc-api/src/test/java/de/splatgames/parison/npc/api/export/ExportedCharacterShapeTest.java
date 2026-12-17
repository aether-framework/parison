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

package de.splatgames.parison.npc.api.export;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.view.ExportViewShape;
import de.splatgames.parison.npc.api.NpcApi;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Holds the character export view to its promise: within version 1 it only grows. The goldens are the shapes of every
 * released minor; a shape may gain lines, never lose one. A new component is added to the view and to a new golden
 * of the next minor; an old golden is never edited.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportedCharacterShapeTest {

    @Test
    @DisplayName("the view is declared as version 1 of core.npc:character/character")
    void declared() {
        assertThat(NpcApi.EXPORT_VIEW.major()).isEqualTo(1);
        assertThat(NpcApi.EXPORT_VIEW.toString()).isEqualTo("core.npc:character/character@1");
    }

    @Test
    @DisplayName("version 1.0 matches its golden shape exactly")
    void currentShape() throws IOException {
        assertThat(ExportViewShape.of(ExportedCharacter.class).text())
                .isEqualTo(ExportViewShape.parse(golden("character-view-1.0.txt")).text());
    }

    @Test
    @DisplayName("nothing of version 1.0 is lost: no component removed, renamed or retyped")
    void onlyGrows() throws IOException {
        final ExportViewShape earlier = ExportViewShape.parse(golden("character-view-1.0.txt"));

        assertThat(ExportViewShape.of(ExportedCharacter.class).lostSince(earlier)).isEmpty();
    }

    /**
     * Reads a golden shape.
     *
     * @param name the file name under {@code export/}
     * @return the text
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String golden(@NotNull final String name) throws IOException {
        try (InputStream in = Objects.requireNonNull(ExportedCharacterShapeTest.class.getResourceAsStream(
                "/export/" + name), name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
