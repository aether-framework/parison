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
package de.splatgames.parison.cutscene.example;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.text.SceneTextActions;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The action that keeps the words of a copied example, {@code core.cutscene.example_texts}: the text of every step in
 * English, German and Japanese, so a project in any of these languages has the example translated.
 *
 * <p>It runs after {@link ExampleAction#COPY}, because a text belongs to a scene that exists. A text that is there
 * already is left as it is, so asking again after a lost answer, or after a person changed a line, changes nothing.
 * Only a scene copied from the example gets the words.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExampleTexts {

    /**
     * Keeps the words of a copied example, {@code core.cutscene.example_texts}.
     */
    @NotNull
    public static final ActionRef<FillExample, FilledExample> FILL = ActionRef.of(CutsceneApi.ID, "example_texts", 1,
            FillExample.class, FilledExample.class);

    /**
     * The start of the export key of every copied example, also of one copied before the key read as words.
     */
    @NotNull
    private static final List<String> KEYS = List.of(ExampleAction.KEY, "example-");

    /**
     * Not instantiable.
     */
    private ExampleTexts() {
    }

    /**
     * Declares the action.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.action(FILL, ExampleTexts::fill)
                .title("Keep the words of a copied example in its three languages")
                .intent(ToolIntent.CHANGE)
                .documents(CutsceneApi.SCENE);
    }

    /**
     * Keeps the words.
     *
     * @param call the call
     * @return how many of the example's texts the scene has now
     * @throws ActionFailure if there is no such scene, or it is no copy of the example
     */
    @NotNull
    private static FilledExample fill(@NotNull final ActionCall<FillExample> call) throws ActionFailure {
        final DocumentRef scene;
        try {
            scene = DocumentRef.of(call.input().scene());
        } catch (final IllegalArgumentException invalid) {
            throw new ActionFailure("There is no such scene, so the example's words were not stored.");
        }
        final Optional<ProjectDocument<Scene>> found = call.find(CutsceneApi.SCENE, scene);
        if (found.isEmpty()) {
            throw new ActionFailure("There is no such scene outside the trash, so the example's words were not "
                    + "stored.");
        }
        final String key = found.get().content().key();
        if (KEYS.stream().noneMatch(key::startsWith)) {
            throw new ActionFailure("The scene \"" + found.get().name() + "\" is no copy of the example, so the "
                    + "example's words were not stored.");
        }
        final List<OwnedText.Slot> slots = ExampleWords.read().steps().stream()
                .map(step -> new OwnedText.Slot("step." + step.id() + ".text",
                        Optional.of(step.says().get(ExampleWords.LANGUAGES.getFirst())), Optional.empty())
                        .inLanguages(step.says()))
                .toList();
        final OwnedTextResult kept = call.actions().run(OwnedText.ACTION,
                OwnedText.ensure(scene, CutsceneApi.ID, "scene." + key, SceneTextActions.TABLE, slots));
        return new FilledExample(kept.strings().size());
    }

    /**
     * The input of {@link #FILL}.
     *
     * @param scene the id of the scene a copy of the example made
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record FillExample(@NotNull @ToolField("The id of the copied example scene") String scene) {

        /**
         * Checks the component.
         *
         * @throws NullPointerException if {@code scene} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FillExample {
            Objects.requireNonNull(scene, "scene");
        }
    }

    /**
     * The output of {@link #FILL}.
     *
     * @param texts how many of the example's texts the scene has now
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record FilledExample(@ToolField("How many of the example's texts the scene has") int texts) {
    }
}
