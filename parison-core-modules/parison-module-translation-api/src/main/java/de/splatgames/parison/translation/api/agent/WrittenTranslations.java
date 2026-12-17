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

package de.splatgames.parison.translation.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The output of {@link TranslationAgents#TRANSLATIONS_ADD} and {@link TranslationAgents#TRANSLATIONS_CHANGE}: how many
 * texts the call proposed, how many already held their text, and what the checks found in the new texts.
 *
 * <p>Whether the proposed texts are stored or wait as suggestions is Parison's to decide and to tell the agent; the
 * output describes the call itself.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param proposed  how many texts the call proposed to write
 * @param unchanged how many items already held their text and were left alone
 * @param problems  what the checks found in the new texts, which are written anyway
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record WrittenTranslations(
        @ToolField("How many texts the call proposed to write") @Range(from = 0, to = Integer.MAX_VALUE) int proposed,
        @ToolField("How many items already held their text and were left alone")
        @Range(from = 0, to = Integer.MAX_VALUE) int unchanged,
        @ToolField("What the checks found in the new texts, which are written anyway")
        @NotNull @Unmodifiable List<Problem> problems) {

    /**
     * Copies the problems.
     *
     * @throws NullPointerException if {@code problems} or one of them is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WrittenTranslations {
        problems = List.copyOf(problems);
    }

    /**
     * What the checks found in one new text.
     *
     * @param entry    the string's id
     * @param language the language code of the text
     * @param checks   the ids of the checks the text fails, such as {@code maxLength}, and {@code outdated} when it
     *                 was written from a source text that has changed since
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Problem(
            @ToolField("Id of the string") @NotNull String entry,
            @ToolField("Language code of the text") @NotNull String language,
            @ToolField("Ids of the checks the new text fails, such as maxLength or placeholderMissing, and outdated "
                    + "when it was written from a source text that has changed since")
            @NotNull @Unmodifiable List<String> checks) {

        /**
         * Validates the components and copies the checks.
         *
         * @throws NullPointerException if a component or a check is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Problem {
            Objects.requireNonNull(entry, "entry");
            Objects.requireNonNull(language, "language");
            checks = List.copyOf(checks);
        }
    }
}
