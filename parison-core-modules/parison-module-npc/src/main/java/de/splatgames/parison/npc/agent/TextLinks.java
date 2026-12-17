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


package de.splatgames.parison.npc.agent;

import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.inherit.Slot;
import de.splatgames.parison.translation.api.StringRef;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps a character's name and description pointing at rows of its own: refuses a save from outside the Characters
 * module that points one of them at a Translation row another character or archetype holds.
 *
 * <p>A character's texts are rows that belong to it; the Characters module writes them and links them. A generic write
 * of the link, by an agent's path write or a raw save, that points the link at someone else's row would make two
 * characters share one text, so that changing one silently changes the other. Such a save is refused with a pointer
 * to the tool that writes texts. Removing a link, or restoring one no other document holds, as an undo does, stays
 * allowed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TextLinks {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private TextLinks() {
    }

    /**
     * Tells why a save of a character or an archetype may not be stored because it points a text at another
     * document's row.
     *
     * @param edit the save, with the project as the writer sees it
     * @return the sentence to show, or {@code null} if the save may be stored
     * @throws NullPointerException if {@code edit} is {@code null}
     */
    @Nullable
    public static String refusal(@NotNull final GuardedEdit<CharacterContent> edit) {
        Objects.requireNonNull(edit, "edit");
        if (edit.source().is(NpcApi.ID)) {
            return null;
        }
        for (final Slot slot : List.of(Slot.NAME, Slot.DESCRIPTION)) {
            final Optional<?> after = slot.of(edit.after().values());
            if (after.isEmpty() || after.equals(slot.of(edit.before().values()))) {
                continue;
            }
            final Optional<ProjectDocument<CharacterContent>> holder = AgentDocuments.all(edit.documents()).stream()
                    .filter(document -> !document.id().equals(edit.document().id()))
                    .filter(document -> holds(document.content(), (StringRef) after.get()))
                    .findFirst();
            if (holder.isPresent()) {
                return "The " + slot.key() + " must point to a Translation row of its own, not to the row of \""
                        + holder.get().name() + "\"; write names and descriptions with npc__character_change or in "
                        + "the character editor. Nothing was changed.";
            }
        }
        return null;
    }

    /**
     * Tells whether a document links a row as its name or its description.
     *
     * @param content the document's content
     * @param row     the row
     * @return whether it holds the row
     */
    private static boolean holds(@NotNull final CharacterContent content, @NotNull final StringRef row) {
        return content.values().name().filter(row::equals).isPresent()
                || content.values().description().filter(row::equals).isPresent();
    }
}
