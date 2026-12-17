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
import de.splatgames.parison.map.api.create.CreateMap;
import de.splatgames.parison.map.api.create.CreatedMap;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.character.CreateCharacter;
import de.splatgames.parison.npc.api.character.CreatedCharacter;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * The action that copies the example into a project: a small map of a pier, the two characters who speak, and the
 * scene that plays on the map with them.
 *
 * <p>The map and the characters are made with the map module's and the characters module's own actions inside this
 * call, so the whole copy is stored together or not at all. The characters stand in gray, since the example brings
 * no figures, and start at the map's points named after them. Nothing of the example is in a project before this
 * action runs, and every run with a new {@code attempt} makes its own map, characters and scene. A run repeated with
 * the same {@code attempt}, because its answer got lost, makes none and names the scene of the first one. The words
 * are not stored here, since the scene does not exist yet while the action runs: the caller stores them with
 * {@link ExampleTexts#FILL} once it has the scene's id.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExampleAction {

    /**
     * Copies the example, {@code core.cutscene.copy_example}.
     */
    @NotNull
    public static final ActionRef<CopyExample, CopiedExample> COPY = ActionRef.of(CutsceneApi.ID, "copy_example", 1,
            CopyExample.class, CopiedExample.class);

    /**
     * The key of the scene before the short tail of the attempt's mark: what the game finds the example by, in words.
     */
    @NotNull
    static final String KEY = "example_pier_evening_";

    /**
     * How many characters of the end of the attempt's mark the key carries: enough to keep apart the copies of one
     * project, few enough that the key still reads as a name.
     */
    private static final int MARK = 6;

    /**
     * Not instantiable.
     */
    private ExampleAction() {
    }

    /**
     * Declares the action.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.action(COPY, ExampleAction::copy)
                .title("Copy the example scene into the project")
                .intent(ToolIntent.ADD)
                .documents(CutsceneApi.SCENE);
    }

    /**
     * Copies the example.
     *
     * @param call the call
     * @return the id of the new scene, or of the scene an earlier run with the same attempt made
     * @throws ActionFailure if the attempt is blank, or the map or a character cannot be made; nothing is stored then
     */
    @NotNull
    private static CopiedExample copy(@NotNull final ActionCall<CopyExample> call) throws ActionFailure {
        final CopyExample input = call.input();
        final String attempt = input.attempt().replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
        if (attempt.isEmpty()) {
            throw new ActionFailure("The copy needs a mark of its own, so nothing was copied.");
        }
        final String key = KEY + attempt.substring(Math.max(0, attempt.length() - MARK));
        final Optional<ProjectDocument<Scene>> earlier = call.documents().documents(CutsceneApi.SCENE).stream()
                .filter(scene -> scene.content().key().equals(key)).findFirst();
        if (earlier.isPresent()) {
            return new CopiedExample(earlier.get().id(), false);
        }
        final ExampleWords words = ExampleWords.read();
        final String language = input.language();
        final CreatedMap map = call.actions().run(CreateMap.ACTION,
                CreateMap.named(ExampleWords.in(words.map(), language)).from(ExampleWords.mapFile()));
        final Map<String, CharacterRef> characters = new HashMap<>();
        for (final ExampleWords.Person person : words.people()) {
            final String place = map.places().get(person.id());
            final CreateCharacter character = CreateCharacter.named(ExampleWords.in(person.name(), language))
                    .keyed("example_" + person.id());
            final CreatedCharacter created = call.actions().run(CreateCharacter.ACTION,
                    place == null ? character : character.livingAt(map.id(), place));
            characters.put(person.id(), CharacterRef.of(created.id()));
        }
        final Scene scene = ExampleScene.build(words, key, DocumentRef.of(map.id()), characters, map.places());
        final JsonNode json = Scene.CODEC.encodeStart(JsonNodeOps.INSTANCE, scene)
                .getOrThrow(IllegalStateException::new);
        final DocumentRef created = call.edits().createDocumentAs(CutsceneApi.SCENE, null,
                ExampleWords.in(words.scene(), language), json);
        return new CopiedExample(created.id(), true);
    }

    /**
     * What to copy.
     *
     * @param language the language tag of the example's words, such as {@code de}; one it is not written in gets
     *                 English
     * @param attempt  a mark the caller keeps until it has the answer, so that asking again after a lost answer does
     *                 not copy a second time
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CopyExample(
            @NotNull @ToolField("The language tag of the names, such as en, de or ja") String language,
            @NotNull @ToolField("A mark that makes a repeated request copy only once") String attempt) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CopyExample {
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(attempt, "attempt");
        }
    }

    /**
     * What was copied.
     *
     * @param scene the id of the scene
     * @param added {@code false} when an earlier run with the same attempt had made it already
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CopiedExample(@NotNull @ToolField("The id of the scene") String scene,
                                @ToolField("False when this attempt had been copied before") boolean added) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if {@code scene} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CopiedExample {
            Objects.requireNonNull(scene, "scene");
        }
    }
}
