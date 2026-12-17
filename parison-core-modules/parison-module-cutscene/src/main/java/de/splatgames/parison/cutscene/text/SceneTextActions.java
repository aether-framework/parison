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

package de.splatgames.parison.cutscene.text;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * The action that stores what people write into the steps of a scene.
 *
 * <p>A text is stored whatever became of its step meanwhile. If the step is gone, the text is set aside and is back as
 * soon as the step is, so nobody's words are lost.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneTextActions {

    /**
     * The name of the table the first stored text of a project's scenes makes, in people's words.
     */
    @NotNull
    public static final String TABLE = "Cutscenes";

    /**
     * Writes texts of a scene in the project's own language, {@code core.cutscene.write_texts}.
     */
    @NotNull
    public static final ActionRef<WriteTexts, WrittenTexts> WRITE = ActionRef.of(CutsceneApi.ID, "write_texts", 1,
            WriteTexts.class, WrittenTexts.class);

    /**
     * Prevents instantiation; the class only has a constant and static methods.
     */
    private SceneTextActions() {
    }

    /**
     * Declares the action.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.action(WRITE, SceneTextActions::write)
                .title("Write the lines of a scene")
                .intent(ToolIntent.CHANGE)
                .documents(CutsceneApi.SCENE)
                .writesTexts(CutsceneApi.SCENE, (scene, extensions, slot) -> SceneTexts.of(scene, extensions)
                        .mayHold(slot), text -> new WriteTexts(text.document(), List.of(new Typed(
                        text.slot(), text.text(), Optional.of(text.shown()), Optional.empty()))));
    }

    /**
     * Stores the texts.
     *
     * @param call the call
     * @return the texts as they are stored now
     * @throws ActionFailure if there is no such scene, if the person may not change it, if a name cannot be one of its
     *                       texts, or if somebody else wrote the same text meanwhile; the message quotes what was
     *                       typed
     */
    @NotNull
    private static WrittenTexts write(@NotNull final ActionCall<WriteTexts> call) throws ActionFailure {
        final WriteTexts input = call.input();
        final String typed = input.texts().stream().map(text -> "\"" + text.text() + "\"")
                .collect(Collectors.joining(", "));
        final DocumentRef scene;
        final List<OwnedText.Slot> slots;
        try {
            scene = DocumentRef.of(input.scene());
            slots = input.texts().stream().map(Typed::slot).toList();
        } catch (final IllegalArgumentException invalid) {
            throw new ActionFailure(invalid.getMessage() + ". Your text: " + typed);
        }
        final Optional<ProjectDocument<Scene>> found = call.find(CutsceneApi.SCENE, scene);
        if (found.isEmpty()) {
            throw new ActionFailure("There is no such scene outside the trash, so nothing was stored. Your text: "
                    + typed);
        }
        if (call.rights(scene).filter(DocumentRights::mayChange).isEmpty()) {
            throw new ActionFailure("You may not change this scene, so nothing was stored. Your text: " + typed);
        }
        if (slots.isEmpty()) {
            return new WrittenTexts(List.of());
        }
        final String key = found.get().content().key();
        final OwnedTextResult stored = call.actions().run(OwnedText.ACTION, OwnedText.write(scene, CutsceneApi.ID,
                "scene." + (key.isBlank() ? found.get().name() : key), slots).inTable(TABLE));
        return new WrittenTexts(stored.strings().stream()
                .map(string -> new Stored(string.slot(), string.string(), string.text())).toList());
    }

    /**
     * The input of {@link #WRITE}.
     *
     * @param scene the id of the scene
     * @param texts the texts, each name at most once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WriteTexts(@NotNull @ToolField("The id of the scene") String scene,
                             @NotNull @ToolField("The texts to store") List<Typed> texts) {

        /**
         * Checks the components and copies the texts.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public WriteTexts {
            Objects.requireNonNull(scene, "scene");
            texts = List.copyOf(Objects.requireNonNull(texts, "texts"));
        }
    }

    /**
     * One text a person wrote.
     *
     * @param name   the text's name, {@code step.<step id>.<name in the step>}
     * @param text   the text; an empty one clears it
     * @param shown  the text the person saw before typing; if another one is stored by now, nothing is written. Empty
     *               to write over any text
     * @param copied the text this one was pasted from, whose translations come along
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Typed(@NotNull @ToolField("The text's name, step.<step id>.<name>") String name,
                        @NotNull @ToolField("The text") String text,
                        @NotNull @ToolField("The text shown before") Optional<String> shown,
                        @NotNull @ToolField("The text it was pasted from") Optional<StringRef> copied) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Typed {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(shown, "shown");
            Objects.requireNonNull(copied, "copied");
        }

        /**
         * Returns the text as Translation takes it.
         *
         * @return the slot
         * @throws IllegalArgumentException if the name is not one a step's text can have
         */
        @NotNull
        private OwnedText.Slot slot() {
            if (!this.name.startsWith(SceneTexts.START)) {
                throw new IllegalArgumentException("No text of a scene is named \"" + this.name + "\"");
            }
            return new OwnedText.Slot(this.name, Optional.of(this.text), this.shown, this.copied);
        }
    }

    /**
     * The output of {@link #WRITE}.
     *
     * @param texts the texts as they are stored now; none for an empty text that was never written before
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WrittenTexts(@NotNull @ToolField("The texts as stored") List<Stored> texts) {

        /**
         * Copies the texts.
         *
         * @throws NullPointerException if {@code texts} is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public WrittenTexts {
            texts = List.copyOf(Objects.requireNonNull(texts, "texts"));
        }
    }

    /**
     * One stored text.
     *
     * @param name   the text's name
     * @param string where Translation keeps it
     * @param text   the text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stored(@NotNull @ToolField("The text's name") String name,
                         @NotNull @ToolField("Where Translation keeps it") StringRef string,
                         @NotNull @ToolField("The text") String text) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Stored {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(string, "string");
            Objects.requireNonNull(text, "text");
        }
    }
}
