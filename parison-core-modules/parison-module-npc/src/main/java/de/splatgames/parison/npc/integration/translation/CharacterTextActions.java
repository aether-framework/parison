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

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.action.DocumentText;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The actions that change a character's texts together with the character: writing a name or a description,
 * trashing a character with its texts and restoring the texts of a restored character.
 *
 * <p>Each action runs Translation's owned-text action inside itself, so the character and its rows are stored
 * together or not at all. A text that cannot be stored is quoted back in the failure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterTextActions {

    /**
     * Writes a name or a description of a character or archetype, {@code core.npc.character_text}.
     */
    @NotNull
    public static final ActionRef<WriteText, WrittenText> WRITE = ActionRef.of(NpcApi.ID, "character_text", 1,
            WriteText.class, WrittenText.class);

    /**
     * Trashes a character or archetype with its texts, {@code core.npc.character_trash}.
     */
    @NotNull
    public static final ActionRef<TrashCharacter, MarkedTexts> TRASH = ActionRef.of(NpcApi.ID, "character_trash", 1,
            TrashCharacter.class, MarkedTexts.class);

    /**
     * Restores the texts of a character or archetype that is back from the trash,
     * {@code core.npc.character_texts_restore}.
     */
    @NotNull
    public static final ActionRef<RestoreTexts, MarkedTexts> RESTORE = ActionRef.of(NpcApi.ID,
            "character_texts_restore", 1, RestoreTexts.class, MarkedTexts.class);

    /**
     * Prevents instantiation; the class only has constants and static methods.
     */
    private CharacterTextActions() {
    }

    /**
     * Declares the actions.
     *
     * @param module the module's declaration
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public static void declare(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module");
        module.action(WRITE, CharacterTextActions::write)
                .title("Write the name or description of a character")
                .intent(ToolIntent.CHANGE)
                .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE)
                .writesTexts(NpcApi.CHARACTER, (character, extensions, slot) -> CharacterTexts.SLOTS.contains(slot),
                        CharacterTextActions::written)
                .writesTexts(NpcApi.ARCHETYPE, (archetype, extensions, slot) -> CharacterTexts.SLOTS.contains(slot),
                        CharacterTextActions::written);
        module.action(TRASH, CharacterTextActions::trash)
                .title("Move a character and its texts to the trash")
                .intent(ToolIntent.DELETE)
                .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE);
        module.action(RESTORE, CharacterTextActions::restore)
                .title("Restore the texts of a character back from the trash")
                .intent(ToolIntent.CHANGE)
                .documents(NpcApi.CHARACTER, NpcApi.ARCHETYPE);
    }

    /**
     * Turns one text an agent writes through the generic text tool into the input of {@link #WRITE}, so that it is
     * stored exactly as the cast editor stores a typed name or description.
     *
     * <p>The agent read the text from the character's owned row, linked or not, so the input says that its base is
     * the row's text: it guards the row whether the character links it or not, and a slot without a row has the empty
     * text.
     *
     * @param text the text, with {@code name} or {@code description} as its slot
     * @return the action's input, guarded by the text the agent read
     */
    @NotNull
    static WriteText written(@NotNull final DocumentText text) {
        return new WriteText(text.document(), text.slot(), text.text(), Optional.of(text.shown()),
                Optional.of(true));
    }

    /**
     * Writes a text and links its row from the character.
     *
     * @param call the call
     * @return the row as written
     * @throws ActionFailure if the person may not change the character or the text cannot be stored; the message
     *                       quotes the typed text
     */
    @NotNull
    static WrittenText write(@NotNull final ActionCall<WriteText> call) throws ActionFailure {
        final WriteText input = call.input();
        final ProjectDocument<CharacterContent> owner = owner(call, input.character(), input.text());
        if (call.rights(DocumentRef.of(owner.id())).filter(DocumentRights::mayChange).isEmpty()) {
            throw new ActionFailure("You may not change \"" + owner.name() + "\", so the text was not stored. Your"
                    + " text: \"" + input.text() + "\"");
        }
        final CharacterTexts.Written written = CharacterTexts.write(owner, input.slot(), input.text(),
                input.base().orElse(null), input.fromRow().orElse(false), rows(call));
        if (written.link().isPresent()) {
            call.edits().set(DocumentRef.of(owner.id()), path(input.slot()), json(written.before().orElse(null)),
                    json(written.link().get()));
        }
        return new WrittenText(written.string().key(), written.string().text(), written.link().isPresent());
    }

    /**
     * Marks the texts of a character as trashed and moves the character to the trash.
     *
     * @param call the call
     * @return the rows marked
     * @throws ActionFailure if the character is not there, if it is named in the version it was created in, which an
     *                       action cannot delete, or if Translation refuses
     */
    @NotNull
    static MarkedTexts trash(@NotNull final ActionCall<TrashCharacter> call) throws ActionFailure {
        final TrashCharacter input = call.input();
        final ProjectDocument<CharacterContent> owner = owner(call, input.character(), null);
        if (input.version() < 1) {
            throw new ActionFailure("\"" + owner.name() + "\" has never been changed since it was created, and such a"
                    + " character is moved to the trash in the project tree, not here. If it was changed in the"
                    + " meantime, try again with its current version.");
        }
        final OwnedTextResult marked = CharacterTexts.mark(owner.id(), true, rows(call));
        call.edits().deleteDocument(DocumentRef.of(owner.id()), input.version());
        return new MarkedTexts(marked.strings().size());
    }

    /**
     * Takes the trash mark from the texts of a character that is back from the trash.
     *
     * @param call the call
     * @return the rows restored
     * @throws ActionFailure if the character is not back from the trash or Translation refuses
     */
    @NotNull
    static MarkedTexts restore(@NotNull final ActionCall<RestoreTexts> call) throws ActionFailure {
        final ProjectDocument<CharacterContent> owner = owner(call, call.input().character(), null);
        return new MarkedTexts(CharacterTexts.mark(owner.id(), false, rows(call)).strings().size());
    }

    /**
     * Finds the character or archetype an action is about.
     *
     * @param call  the call
     * @param id    the document's id
     * @param typed the text the person typed, quoted in the failure; {@code null} for none
     * @return the document
     * @throws ActionFailure if there is no such character or archetype outside the trash
     */
    @NotNull
    private static ProjectDocument<CharacterContent> owner(@NotNull final ActionCall<?> call,
                                                           @NotNull final String id,
                                                           @Nullable final String typed) throws ActionFailure {
        final DocumentRef document = DocumentRef.of(id);
        final Optional<ProjectDocument<CharacterContent>> found = call.find(NpcApi.CHARACTER, document)
                .or(() -> call.find(NpcApi.ARCHETYPE, document));
        if (found.isEmpty()) {
            throw new ActionFailure("There is no such character or archetype outside the trash, so nothing was"
                    + " changed." + (typed == null ? "" : " Your text: \"" + typed + "\""));
        }
        return found.get();
    }

    /**
     * Returns the way to Translation inside an action: its owned-text action, run nested.
     *
     * @param call the call
     * @return the requests' runner
     */
    @NotNull
    private static TextRows rows(@NotNull final ActionCall<?> call) {
        return request -> call.actions().run(OwnedText.ACTION, request);
    }

    /**
     * Returns the path of a text in a character.
     *
     * @param slot {@code name} or {@code description}
     * @return {@code /values/name} or {@code /values/description}
     */
    @NotNull
    static DocumentPath path(@NotNull final String slot) {
        return DocumentPath.ROOT.property("values").property(slot);
    }

    /**
     * Writes a row reference as JSON.
     *
     * @param string the reference, or {@code null}
     * @return its JSON, or {@code null}
     */
    @Nullable
    static JsonNode json(@Nullable final StringRef string) {
        return string == null ? null
                : StringRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, string).getOrThrow(IllegalStateException::new);
    }

    /**
     * The input of {@link #WRITE}.
     *
     * @param character the id of the character or archetype
     * @param slot      {@code name} or {@code description}
     * @param text      the text the person typed
     * @param base      the text the person's editor showed; empty to write over any text
     * @param fromRow   {@code true} if {@code base} is the text of the character's owned row as Translation lists it,
     *                  as an agent reads it: it then guards the row whether the character links it or not, and a slot
     *                  without a row counts as empty; empty or {@code false} for an editor's base, which guards the
     *                  row only while the character links it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WriteText(@NotNull String character, @NotNull String slot, @NotNull String text,
                            @NotNull Optional<String> base, @NotNull Optional<Boolean> fromRow) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public WriteText {
            Objects.requireNonNull(character, "character");
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(base, "base");
            Objects.requireNonNull(fromRow, "fromRow");
        }

        /**
         * Creates the input of a text an editor writes, whose base guards the row only while the character links it.
         *
         * @param character the id of the character or archetype
         * @param slot      {@code name} or {@code description}
         * @param text      the text the person typed
         * @param base      the text the person's editor showed; empty to write over any text
         * @throws NullPointerException if an argument is {@code null}
         */
        public WriteText(@NotNull final String character, @NotNull final String slot, @NotNull final String text,
                         @NotNull final Optional<String> base) {
            this(character, slot, text, base, Optional.empty());
        }
    }

    /**
     * The output of {@link #WRITE}.
     *
     * @param key    the row's key, which never changes
     * @param text   the text the row holds now
     * @param linked whether the character links the row only from now on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WrittenText(@NotNull String key, @NotNull String text, boolean linked) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public WrittenText {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * The input of {@link #TRASH}.
     *
     * @param character the id of the character or archetype
     * @param version   the document's version the person saw
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TrashCharacter(@NotNull String character, long version) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if {@code character} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TrashCharacter {
            Objects.requireNonNull(character, "character");
        }
    }

    /**
     * The input of {@link #RESTORE}.
     *
     * @param character the id of the character or archetype, back from the trash
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RestoreTexts(@NotNull String character) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if {@code character} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RestoreTexts {
            Objects.requireNonNull(character, "character");
        }
    }

    /**
     * The output of {@link #TRASH} and {@link #RESTORE}.
     *
     * @param texts how many texts were marked
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record MarkedTexts(int texts) {
    }
}
