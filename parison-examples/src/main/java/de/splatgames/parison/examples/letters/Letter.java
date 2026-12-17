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
package de.splatgames.parison.examples.letters;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A letter the player finds: its paragraphs in order. The texts of the paragraphs are not here, they are in
 * Translation.
 *
 * @param paragraphs the paragraphs
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Letter(@NotNull List<Paragraph> paragraphs) {

    /**
     * Copies the paragraphs.
     *
     * @throws NullPointerException if {@code paragraphs} is or contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Letter {
        paragraphs = List.copyOf(Objects.requireNonNull(paragraphs, "paragraphs"));
    }

    /**
     * Returns a letter without paragraphs.
     *
     * @return the content of a new letter
     */
    @NotNull
    public static Letter empty() {
        return new Letter(List.of());
    }

    /**
     * One paragraph of a letter.
     *
     * @param id   the stable id, which the paragraph keeps for as long as it exists and wherever it is moved
     * @param hint what a translator should know, shown beside the text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Paragraph(@NotNull String id, @NotNull String hint) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Paragraph {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(hint, "hint");
        }
    }
}
