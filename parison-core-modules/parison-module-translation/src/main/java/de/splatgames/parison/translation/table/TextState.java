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

package de.splatgames.parison.translation.table;

import de.splatgames.parison.module.api.work.ProgressState;
import org.jetbrains.annotations.NotNull;

/**
 * The one state a text of an entry is in, which decides the queue it is listed in.
 *
 * <p>{@link TranslationTable#state(TranslationTable.Entry, String)} derives it; the constants are declared in order of
 * precedence, and the first that applies wins. A text is in exactly one state, so the counts of a language add up to
 * the number of entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationTable#state(TranslationTable.Entry, String)
 */
public enum TextState {

    /**
     * The entry has no text in the language, or only white space.
     */
    MISSING(ProgressState.MISSING),

    /**
     * The source text changed after the translation was written: its {@linkplain TranslationTable.Text#basis() basis}
     * differs from the hash of the current source text.
     */
    OUTDATED(ProgressState.ATTENTION),

    /**
     * A check fails with an error, or with a warning the translator has not dismissed; or the translation exists and
     * the source text is missing.
     */
    PROBLEM(ProgressState.PROBLEM),

    /**
     * The text is typed but not confirmed.
     */
    DRAFT(ProgressState.IN_PROGRESS),

    /**
     * The table asks for reviews, and the text is not approved as it stands.
     */
    REVIEW(ProgressState.IN_PROGRESS),

    /**
     * Nothing is left to do: confirmed, current, without an open problem and, when the table asks for reviews,
     * approved.
     */
    DONE(ProgressState.DONE);

    /**
     * The state the shell shows for it.
     */
    @NotNull
    private final ProgressState progress;

    /**
     * Creates a state.
     *
     * @param progress the state the shell shows for it
     */
    TextState(@NotNull final ProgressState progress) {
        this.progress = progress;
    }

    /**
     * Returns the generic state the shell shows for this state in the document's progress.
     *
     * @return {@link ProgressState#ATTENTION} for {@link #OUTDATED}, {@link ProgressState#IN_PROGRESS} for
     *         {@link #DRAFT} and {@link #REVIEW}, and the state of the same name otherwise
     */
    @NotNull
    public ProgressState progressState() {
        return this.progress;
    }
}
