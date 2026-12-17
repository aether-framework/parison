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
package de.splatgames.parison.module.api.action;

import de.splatgames.parison.module.api.extension.Extensions;
import org.jetbrains.annotations.NotNull;

/**
 * Tells which text slots a document has, so that the generic text tool refuses a text for a slot the document does
 * not have before anything is written.
 *
 * <p>A module gives it to
 * {@link ActionSpec#writesTexts(de.splatgames.parison.module.api.document.DocumentType, TextSlots,
 * java.util.function.Function)} beside the function that turns a text into its action's input. The tool asks it with
 * the document as it is stored, for every text of a call, and refuses the whole call when one slot is unknown: a text
 * for a slot the document lacks would land in a row nobody ever sees. A module whose slots come from the document's
 * own content, such as a dialog's lines, answers from that content; one with fixed slots answers from its list:
 * {@snippet lang=java :
 * module.action(CharacterTextActions.WRITE, CharacterTextActions::write)
 *         .title("Write the name or description of a character")
 *         .intent(ToolIntent.CHANGE)
 *         .documents(NpcApi.CHARACTER)
 *         .writesTexts(NpcApi.CHARACTER, (character, extensions, slot) -> SLOTS.contains(slot),
 *                 CharacterTextActions::written);
 * }
 *
 * <p>Implementations must be stateless and thread-safe; they must not throw for a slot they do not know but answer
 * {@code false}.
 *
 * @param <T> the content type of the documents
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface TextSlots<T> {

    /**
     * Tells whether a document has a text slot.
     *
     * @param content    the document's content as it is stored
     * @param extensions what the modules the project uses contribute, for slots of parts other modules describe,
     *                   such as a dialog node kind of another module
     * @param slot       the slot the agent names
     * @return {@code true} if the document has the slot, or if it holds a part the module cannot judge (one of a
     *         module the project does not use any more, kept as it was); {@code false} if it has no such slot
     */
    boolean has(@NotNull final T content, @NotNull final Extensions extensions, @NotNull final String slot);
}
