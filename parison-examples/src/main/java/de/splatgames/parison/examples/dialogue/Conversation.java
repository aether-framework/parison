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

package de.splatgames.parison.examples.dialogue;

import de.splatgames.parison.module.api.document.ProjectLanguages;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * The content of the example conversation: its lines and the languages its voice lines are recorded in.
 *
 * @param lines  the lines of the conversation, in the order they are spoken
 * @param voiced the languages the voice actors record the lines in, as BCP 47 tags
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Conversation(@NotNull List<String> lines, @NotNull List<String> voiced) {

    /**
     * Returns a conversation without lines, recorded in no language yet.
     *
     * @return the content of a new conversation
     */
    @NotNull
    public static Conversation empty() {
        return new Conversation(List.of(), List.of());
    }

    /**
     * Returns the conversation recorded in every language of the project as well: the project's languages that are
     * missing are added after the ones it has, and none is removed.
     *
     * @param project the project's languages
     * @return this conversation if it is recorded in every project language already, else a copy that is
     */
    @NotNull
    public Conversation voicedIn(@NotNull final ProjectLanguages project) {
        final List<String> missing = project.missingFrom(this.voiced);
        if (missing.isEmpty()) {
            return this;
        }
        final List<String> all = new ArrayList<>(this.voiced);
        all.addAll(missing);
        return new Conversation(this.lines, all);
    }
}
