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

package de.splatgames.parison.cutscene.export;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.ExportedStep;
import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFinding;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.step.StepKinds;
import de.splatgames.parison.cutscene.check.SceneCheck;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.time.MapGround;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;

/**
 * Exports a scene, {@code core.cutscene/export@1}, and offers the formats there are as
 * {@link CutsceneApi#EXPORTS}.
 *
 * <p>The scene is checked first. A scene that flashes is written only with the yes to exactly the flashing the check
 * found now; a format refuses only what it cannot write, and says which steps. Everything else the check found goes
 * into the open format's files as problems, so nothing is dropped without a word.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneExportAction {

    /**
     * The action that exports a scene.
     */
    @NotNull
    public static final ActionRef<ExportScene, ExportedFiles> EXPORT = ActionRef.of(CutsceneApi.ID, "export", 1,
            ExportScene.class, ExportedFiles.class);

    /**
     * Why a scene that flashes is not written without a yes.
     */
    @NotNull
    private static final LocalizedText FLASHES = LocalizedText.of("This scene flashes in a way that can cause "
                    + "seizures. Look at the problems the check shows, then export again with the yes to this "
                    + "flashing.",
            Map.of("de", "Diese Szene blitzt auf eine Weise, die Anfälle auslösen kann. Sieh dir die Probleme an, die "
                            + "die Prüfung zeigt, und exportiere dann erneut mit dem Ja zu diesem Blitzen.",
                    "ja", "このシーンは発作を引き起こすおそれのある点滅をします。チェックが示す問題を確認し、"
                            + "この点滅への同意を付けてもう一度書き出してください。"));

    /**
     * Why a scene is not written when Translation cannot hand out its texts.
     */
    @NotNull
    private static final LocalizedText UNREAD = LocalizedText.of("The texts of this scene cannot be read, because the "
                    + "Translation module does not answer. Nothing was exported, so no text is lost.",
            Map.of("de", "Die Texte dieser Szene sind nicht lesbar, weil das Übersetzungsmodul nicht antwortet. Nichts "
                            + "wurde exportiert, also geht kein Text verloren.",
                    "ja", "翻訳モジュールが応答しないため、このシーンのテキストを読めません。何も書き出していないので、"
                            + "テキストは失われていません。"));

    /**
     * Why a scene is not written when a text of it stands in two rows of the translation tables.
     */
    @NotNull
    private static final LocalizedText TWICE = LocalizedText.of("A text of the steps named here is kept in two rows of "
                    + "the translation tables, so the export cannot tell which one counts and exports nothing. Delete "
                    + "one of the rows.",
            Map.of("de", "Ein Text der genannten Schritte steht in zwei Zeilen der Übersetzungstabellen, darum ist "
                            + "unklar, welche gilt, und es wird nichts exportiert. Lösche eine der Zeilen.",
                    "ja", "ここに挙げたステップのテキストが翻訳表の2つの行にあるため、どちらが正しいか分からず、"
                            + "何も書き出しません。どちらかの行を削除してください。"));

    /**
     * Not instantiable.
     */
    private SceneExportAction() {
    }

    /**
     * Defines the action and the service of the formats.
     *
     * @param module the module
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.service(CutsceneApi.EXPORTS, "1.0", call -> ProjectExports.of(call.extensions()));
        module.action(EXPORT, SceneExportAction::export)
                .title("Export a scene")
                .intent(ToolIntent.READ)
                .documents(CutsceneApi.SCENE, CutsceneApi.SETTINGS);
    }

    /**
     * Checks and exports a scene.
     *
     * @param call the call
     * @return the files, or why they were not written
     * @throws ActionFailure if there is no such scene or no such format
     */
    @NotNull
    private static ExportedFiles export(@NotNull final ActionCall<ExportScene> call) throws ActionFailure {
        final ExportScene request = call.input();
        final Optional<StepKinds> kinds = call.services().find(CutsceneApi.KINDS);
        final Optional<SceneExports> exports = call.services().find(CutsceneApi.EXPORTS);
        if (kinds.isEmpty() || exports.isEmpty()) {
            throw new ActionFailure("Exporting a scene needs the Cutscenes module in this project");
        }
        final KnownSteps known = KnownSteps.of(kinds.get());
        final String name = request.format().orElse(SceneExports.OPEN);
        final OpenSceneFormat open = new OpenSceneFormat(known);
        final List<String> clash = exports.get().leftOut().getOrDefault(name, List.of());
        if (!name.equals(SceneExports.OPEN) && !clash.isEmpty()) {
            throw new ActionFailure("More than one module offers a format named " + name + " ("
                    + String.join(", ", clash) + "), so it is not clear which one is meant. Turn all but one of "
                    + "them off.");
        }
        final SceneFormat format = name.equals(SceneExports.OPEN) ? open : exports.get().format(name)
                .orElseThrow(() -> new ActionFailure("No module turned on in this project offers the format "
                        + name));
        final ProjectDocument<Scene> document = call.find(CutsceneApi.SCENE, DocumentRef.of(request.scene()))
                .orElseThrow(() -> new ActionFailure("There is no such scene outside the trash"));
        final List<Problem> found = new ArrayList<>();
        new SceneCheck().check(document, CheckContext.of(call.project(), call.documents(), call.services(),
                Extensions.none(), found::add), known);
        final Optional<TranslationStrings> strings = call.services().find(TranslationApi.STRINGS, "^1.0");
        final Optional<Map<String, Map<String, String>>> owned = strings.isEmpty() ? Optional.of(Map.of())
                : strings.get().owned(DocumentRef.of(document.id()));
        final ExportedScene scene = SceneExporter.of(document.id(), document.name(), known,
                names(call, document.content(), document.name(), owned.orElse(Map.of())));
        final Optional<String> flashing = FlashingConsent.token(document.id(), found);
        if (flashing.isPresent() && !flashing.equals(request.flashing())) {
            return ExportedFiles.refused(format.name(), FormatRefusal.of(FLASHES), flashing, List.of());
        }
        if (owned.isEmpty()) {
            return ExportedFiles.refused(format.name(), FormatRefusal.of(UNREAD), Optional.empty(), List.of());
        }
        final List<String> twice = strings.flatMap(texts -> texts.ownedTwice(DocumentRef.of(document.id())))
                .orElse(Set.of()).stream().map(SceneExportAction::stepOf).distinct().sorted().toList();
        if (!twice.isEmpty()) {
            return ExportedFiles.refused(format.name(), FormatRefusal.of(TWICE), Optional.empty(), twice);
        }
        final Optional<FormatRefusal> refusal = format.refusal(scene);
        if (refusal.isPresent()) {
            return ExportedFiles.refused(format.name(), refusal.get(), Optional.empty(),
                    format == open ? OpenSceneRefusal.stepIds(scene, known) : refused(format, scene));
        }
        final FileSet files = format == open ? open.write(scene, found, flashing) : format.write(scene);
        return new ExportedFiles(format.name(), files.paths().stream().map(path -> WrittenFile.of(path,
                files.bytes(path))).toList(), Optional.empty());
    }

    /**
     * Returns the steps a format refuses, in the order the scene lists them.
     *
     * @param format the format
     * @param scene  the scene
     * @return the ids of the steps
     */
    @NotNull
    private static List<String> refused(@NotNull final SceneFormat format, @NotNull final ExportedScene scene) {
        final Set<String> named = format.target().findings(scene).stream().filter(SceneFinding::refuses)
                .flatMap(finding -> finding.steps().stream()).collect(Collectors.toSet());
        return Stream.concat(scene.allSteps().stream().map(ExportedStep::id), named.stream().sorted())
                .filter(named::contains).distinct().toList();
    }

    /**
     * Returns what the ids of a scene are called in the project.
     *
     * @param call  the call
     * @param scene the scene
     * @param name  the name of its document
     * @param owned the words of the scene's texts by language, by their places in the scene, as Translation keeps
     *              them for the scene's document whatever their keys became
     * @return the names
     */
    @NotNull
    private static ProjectNames names(@NotNull final ActionCall<ExportScene> call, @NotNull final Scene scene,
                                      @NotNull final String name,
                                      @NotNull final Map<String, Map<String, String>> owned) {
        final Optional<Maps> maps = call.services().find(MapApi.MAPS);
        final Ground ground = maps.<Ground>map(MapGround::new).orElse(Ground.NONE);
        final Map<String, String> characters = new HashMap<>();
        call.documents().documents(NpcApi.CHARACTER).forEach(character -> characters.put(character.id(),
                character.content().key()));
        final Optional<World> world = call.services().find(WorldApi.WORLD_SERVICE);
        final Map<String, String> flags = world.map(found -> found.settings().flags().stream()
                .collect(Collectors.toMap(FlagDeclaration::id, FlagDeclaration::key, (first, second) -> first)))
                .orElse(Map.of());
        final Map<String, String> variables = world.map(found -> found.settings().variables().stream()
                .collect(Collectors.toMap(VariableDeclaration::id, VariableDeclaration::key, (first, second) -> first)))
                .orElse(Map.of());
        final String owner = ProjectNames.owner(scene, name);
        return new ProjectNames(scene, owner, ground::position,
                place -> maps.flatMap(known -> known.location(place)).map(Location::object)
                        .map(MapObject::name).filter(text -> !text.isBlank()),
                characters, flags, variables, key -> key.startsWith(owner + ".")
                        ? owned.getOrDefault(key.substring(owner.length() + 1), Map.of()) : Map.of());
    }

    /**
     * Returns the id of the step a text of a scene belongs to.
     *
     * @param slot the place of the text in the scene, such as {@code step.hello.text}
     * @return the id of its step, such as {@code hello}
     */
    @NotNull
    private static String stepOf(@NotNull final String slot) {
        final String rest = slot.startsWith("step.") ? slot.substring("step.".length()) : slot;
        final int dot = rest.indexOf('.');
        return dot < 0 ? rest : rest.substring(0, dot);
    }

    /**
     * What to export.
     *
     * @param scene    the id of the scene
     * @param format   the name of the format; the open format {@code parison-scene} if empty
     * @param flashing the yes to the flashing of the scene, as an earlier answer gave it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ExportScene(@NotNull @ToolField("The id of the scene") String scene,
                              @NotNull @ToolField("The name of the format; parison-scene, the open JSON, if left out")
                              Optional<String> format,
                              @NotNull @ToolField("The yes to the flashing of the scene, as an earlier answer asked")
                              Optional<String> flashing) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ExportScene {
            Objects.requireNonNull(scene, "scene");
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(flashing, "flashing");
        }
    }

    /**
     * The files of an export, or why there are none.
     *
     * @param format  the name of the format
     * @param files   the files; empty if the scene was refused
     * @param refused why the scene was not written
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ExportedFiles(@NotNull @ToolField("The name of the format") String format,
                                @NotNull @ToolField("The files written") List<WrittenFile> files,
                                @NotNull @ToolField("Why the scene was not written") Optional<Refused> refused) {

        /**
         * Checks the components and copies the files.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ExportedFiles {
            Objects.requireNonNull(format, "format");
            files = List.copyOf(files);
            Objects.requireNonNull(refused, "refused");
        }

        /**
         * Returns a refusal.
         *
         * @param format   the name of the format
         * @param refusal  why
         * @param flashing the yes the next export must carry, if the scene flashes
         * @param steps    the ids of the steps the refusal is about
         * @return the answer without files
         */
        @NotNull
        static ExportedFiles refused(@NotNull final String format, @NotNull final FormatRefusal refusal,
                                     @NotNull final Optional<String> flashing, @NotNull final List<String> steps) {
            final Map<String, String> reason = new HashMap<>(refusal.reason().translations());
            reason.put("en", refusal.reason().text());
            return new ExportedFiles(format, List.of(), Optional.of(new Refused(reason, refusal.instead(),
                    flashing, steps)));
        }
    }

    /**
     * Why a scene was not written.
     *
     * @param reason   why, by language: {@code en}, {@code de} and {@code ja}
     * @param instead  a format that would write the scene
     * @param flashing the yes to send with the next export, when the scene flashes
     * @param steps    the ids of the steps the refusal is about, in the order the scene lists them; empty when it is
     *                 about the whole scene
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Refused(@NotNull @ToolField("Why, by language: en, de and ja") Map<String, String> reason,
                          @NotNull @ToolField("A format that would write the scene") Optional<String> instead,
                          @NotNull @ToolField("The yes to send as flashing with the next export, after looking at "
                                  + "the flashing the check found") Optional<String> flashing,
                          @NotNull @ToolField("The ids of the steps the refusal is about") List<String> steps) {

        /**
         * Checks the components and copies the reason.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Refused {
            reason = Map.copyOf(reason);
            Objects.requireNonNull(instead, "instead");
            Objects.requireNonNull(flashing, "flashing");
            steps = List.copyOf(steps);
        }
    }

    /**
     * One file of an export.
     *
     * @param path     the path in the export
     * @param encoding {@code utf-8} for text, {@code base64} for anything else
     * @param content  the content in that encoding
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WrittenFile(@NotNull @ToolField("The path in the export") String path,
                              @NotNull @ToolField("utf-8 for text, base64 for anything else") String encoding,
                              @NotNull @ToolField("The content in that encoding") String content) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public WrittenFile {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(encoding, "encoding");
            Objects.requireNonNull(content, "content");
        }

        /**
         * Returns a file as text if it is text, otherwise in Base64.
         *
         * @param path    the path
         * @param content the bytes
         * @return the file
         */
        @NotNull
        static WrittenFile of(@NotNull final String path, @NotNull final byte[] content) {
            try {
                return new WrittenFile(path, "utf-8", StandardCharsets.UTF_8.newDecoder()
                        .decode(ByteBuffer.wrap(content)).toString());
            } catch (final CharacterCodingException binary) {
                return new WrittenFile(path, "base64", Base64.getEncoder().encodeToString(content));
            }
        }
    }
}
