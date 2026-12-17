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

package de.splatgames.parison.npc.integration.translation;

import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The steps that keep a character's texts in Translation, independent of how the requests reach Translation.
 *
 * <p>Every step runs inside one action, so the character's change and its rows' change are stored together or not at
 * all. Each step sends at most one request that changes a table, since the requests of one action all read the tables
 * as they were before it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterTexts {

    /**
     * The slots of a character's texts.
     */
    @NotNull
    static final List<String> SLOTS = List.of("name", "description");

    /**
     * The name of the table the module's texts go into when it is made: the module's display name in its own
     * language, so every person reads the table's name in theirs.
     */
    @NotNull
    static final String TABLE_NAME = "Characters";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private CharacterTexts() {
    }

    /**
     * Writes one text of a character or archetype: finds its row or adds it with the text, writes the text when the
     * row holds another, and tells whether the character still has to link the row.
     *
     * @param owner the character or archetype
     * @param slot  {@code name} or {@code description}
     * @param text  the text the person typed
     * @param base  the text the person's editor showed, or {@code null} to write over any text; unless
     *              {@code fromRow}, it guards the row only while the owner links it, since an unlinked row was never
     *              what the editor showed
     * @param fromRow whether {@code base} is the text of the owned row as Translation lists it, as an agent reads it:
     *              it then guards the row whether the owner links it or not, and a missing row counts as the empty
     *              text, so a base that is not empty is refused when the row is gone
     * @param rows  the way to Translation
     * @return the row as written and the link to store, if any
     * @throws ActionFailure if the text cannot be stored; the message quotes the typed text
     */
    @NotNull
    static Written write(@NotNull final ProjectDocument<CharacterContent> owner, @NotNull final String slot,
                         @NotNull final String text, @Nullable final String base, final boolean fromRow,
                         @NotNull final TextRows rows)
            throws ActionFailure {
        Objects.requireNonNull(text, "text");
        if (!SLOTS.contains(Objects.requireNonNull(slot, "slot"))) {
            throw new ActionFailure("A character has no text \"" + slot + "\", only a name and a description, so the"
                    + " text was not stored. Your text: \"" + text + "\"");
        }
        final DocumentRef document = DocumentRef.of(owner.id());
        if (fromRow && base != null && !base.isEmpty()) {
            // The row must hold the text the agent read: Translation refuses a missing, set aside or changed row.
            final OwnedTextResult.OwnedString written = rows.run(OwnedText.write(document, NpcApi.ID, slot, text,
                    base)).string(slot).orElseThrow(() -> new ActionFailure("Translation did not answer for the "
                    + slot + " text, so it was not stored. Your text: \"" + text + "\""));
            final Optional<StringRef> linked = linked(owner.content(), slot);
            return new Written(written, linked,
                    linked.equals(Optional.of(written.string())) ? Optional.empty() : Optional.of(written.string()));
        }
        final OwnedTextResult.OwnedString found = rows.run(OwnedText.ensure(document, NpcApi.ID,
                        owner.content().key(), TABLE_NAME, Map.of(slot, text))).string(slot)
                .orElseThrow(() -> new ActionFailure("Translation did not answer for the " + slot + " text, so it was"
                        + " not stored. Your text: \"" + text + "\""));
        if (found.retired()) {
            throw new ActionFailure("The " + slot + " text " + found.key() + " still belongs to a character in the"
                    + " trash, so it was not stored; restore the character's texts first. Your text: \"" + text
                    + "\"");
        }
        OwnedTextResult.OwnedString written = found;
        final Optional<StringRef> linked = linked(owner.content(), slot);
        if (!found.text().equals(text)) {
            // The editor showed this row only while the owner links it; otherwise it showed an inherited text or a
            // row a restore, undo or import has since unlinked, and that text says nothing about the row.
            final String shown = fromRow || linked.equals(Optional.of(found.string())) ? base : found.text();
            written = rows.run(OwnedText.write(document, NpcApi.ID, slot, text, shown)).string(slot).orElse(found);
        }
        return new Written(written, linked,
                linked.equals(Optional.of(written.string())) ? Optional.empty() : Optional.of(written.string()));
    }

    /**
     * Marks every text of a character or archetype as belonging to a trashed owner, or takes the mark away.
     *
     * @param owner   the id of the character or archetype
     * @param retired {@code true} to mark, {@code false} to take the mark away
     * @param rows    the way to Translation
     * @return the rows marked
     * @throws ActionFailure if Translation refuses
     */
    @NotNull
    static OwnedTextResult mark(@NotNull final String owner, final boolean retired, @NotNull final TextRows rows)
            throws ActionFailure {
        final DocumentRef document = DocumentRef.of(owner);
        return rows.run(retired ? OwnedText.retire(document, NpcApi.ID) : OwnedText.restore(document, NpcApi.ID));
    }

    /**
     * Returns the row a character's own values link for a slot.
     *
     * @param content the character
     * @param slot    {@code name} or {@code description}
     * @return the linked row, empty if the character leaves the text to its archetype
     */
    @NotNull
    static Optional<StringRef> linked(@NotNull final CharacterContent content, @NotNull final String slot) {
        return "name".equals(slot) ? content.values().name() : content.values().description();
    }

    /**
     * The outcome of writing a text.
     *
     * @param string the row as written
     * @param before the row the character linked before, if any
     * @param link   the row the character has to link now, empty if it already does
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Written(@NotNull OwnedTextResult.OwnedString string, @NotNull Optional<StringRef> before,
                   @NotNull Optional<StringRef> link) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        Written {
            Objects.requireNonNull(string, "string");
            Objects.requireNonNull(before, "before");
            Objects.requireNonNull(link, "link");
        }
    }
}
