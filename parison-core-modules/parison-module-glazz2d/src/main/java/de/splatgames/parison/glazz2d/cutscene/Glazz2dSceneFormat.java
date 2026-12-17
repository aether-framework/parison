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
package de.splatgames.parison.glazz2d.cutscene;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.export.ExportedOutcome;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.ExportedSpot;
import de.splatgames.parison.cutscene.api.export.ExportedStep;
import de.splatgames.parison.cutscene.api.export.ExportedText;
import de.splatgames.parison.cutscene.api.export.SceneFeature;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.text.TreeText;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The format "Glazz2D cutscene": a scene as one declarative {@value #SCENE_FILE} in the step names the Starely
 * pipeline has always used, with its texts in one table per language beside it, as the Glazz2D character export
 * writes them.
 *
 * <p>The scene file holds the scene's export name, whether the player may skip it, the cast by key with the cell each
 * one starts on, and the steps in order. Every step has its {@code id} and {@code op} ({@code move}, {@code say},
 * {@code branch}, {@code wait}, {@code set}, {@code end}, {@code spawn}, {@code remove}, {@code face}, {@code camera},
 * {@code fade}, {@code shake}, {@code letterbox}, {@code sound}, {@code sound_stop}), when it starts ({@code with} or
 * {@code after} another step, {@code delay} in milliseconds), {@code async} for a step the scene does not wait for,
 * and a set {@code length}. Places are a map's id and a {@code cell}; texts are their keys, whose words stand in
 * {@code lang/<language>.json}. Under {@code missing} the file names every text that has no words in a language
 * another text of the scene has, so the person sees what is still to write.
 *
 * <p>What the engine cannot play is said by {@link #TARGET} in words, and the open JSON is offered instead. Instances
 * are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.4.0
 */
public final class Glazz2dSceneFormat implements SceneFormat {

    /**
     * The format's name.
     */
    @NotNull
    public static final String NAME = "glazz2d";

    /**
     * The path of the scene file in the export.
     */
    @NotNull
    public static final String SCENE_FILE = "cutscene.json";

    /**
     * What the engine plays, leaves out and how large its picture is: 480 by 270 pixels.
     */
    @NotNull
    public static final SceneTarget TARGET = SceneTarget.of(NAME, LocalizedText.of("Glazz2D cutscene",
                    Map.of("de", "Glazz2D-Zwischensequenz", "ja", "Glazz2D カットシーン")))
            .plays(CoreSteps.WALK, CoreSteps.LINE, CoreSteps.CHOICE, CoreSteps.WAIT, CoreSteps.CHANGE, CoreSteps.END,
                    CoreSteps.PLACE, CoreSteps.LEAVE, CoreSteps.TURN, CoreSteps.CAMERA, CoreSteps.FADE,
                    CoreSteps.SHAKE, CoreSteps.BARS, CoreSteps.SOUND_START, CoreSteps.SOUND_STOP)
            .supports(SceneFeature.TOGETHER, SceneFeature.DELAY, SceneFeature.GOES_ON, SceneFeature.EXACT_LENGTH,
                    SceneFeature.ANSWER_CHANGES, SceneFeature.NO_SKIP, SceneFeature.PACE, SceneFeature.START_PLACES)
            .effects(Effect.FLAG, Effect.VARIABLE).needsCells().maxAnswers(4).picture(480, 270)
            .leavesOut(SceneFeature.TRIGGER, text("Draw where the scene starts on the map's Cutscene Triggers layer",
                    "Zeichne den Start der Szene auf der Ebene „Cutscene Triggers“ der Karte",
                    "シーンの開始位置はマップの Cutscene Triggers レイヤーに描いてください"))
            .leavesOut(SceneFeature.ONCE, text("Your game's save remembers what has played",
                    "Was schon lief, merkt sich der Spielstand deines Spiels", "再生済みかどうかはゲームのセーブが覚えます"))
            .leavesOut(SceneFeature.START_BY_DAY, text("Who starts by their day stands where your game has them",
                    "Wer nach seinem Tagesablauf beginnt, steht, wo dein Spiel ihn hat", "日課で始まる人物はゲームが置いた位置に立ちます"))
            .leavesOut(SceneFeature.AFTERWARD, text("After the scene your game puts everybody back to their day",
                    "Nach der Szene schickt dein Spiel alle zurück in ihren Tagesablauf", "シーンの後はゲームが全員を日課へ戻します"))
            .leavesOut(SceneFeature.EXPRESSION, text("Glazz2D shows one portrait per character",
                    "Glazz2D zeigt ein Porträt je Figur", "Glazz2D はキャラクターごとに一枚の肖像を表示します"))
            .leavesOut(SceneFeature.VOICE, text("Glazz2D shows lines as text", "Glazz2D zeigt Sätze als Text",
                    "Glazz2D はセリフを文字で表示します"))
            .build();

    /**
     * The version of the files' layout.
     */
    private static final int FORMAT = 1;

    /**
     * Makes the files' nodes.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Creates the format.
     */
    public Glazz2dSceneFormat() {
        // Stateless.
    }

    /**
     * Returns a text in English, German and Japanese.
     *
     * @param english  the English text
     * @param german   the German text
     * @param japanese the Japanese text
     * @return the text
     */
    @NotNull
    private static LocalizedText text(@NotNull final String english, @NotNull final String german,
                                      @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }

    /**
     * Returns {@link #TARGET}.
     *
     * @return what the engine plays
     */
    @NotNull
    @Override
    public SceneTarget target() {
        return TARGET;
    }

    /**
     * Describes the files.
     *
     * @return the description in English
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("One cutscene.json per scene for the Glazz2D engine, with the texts per language and the "
                + "texts that have no words yet");
    }

    /**
     * Describes the files in German and Japanese.
     *
     * @return the description by language
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of("de", "Eine cutscene.json je Szene für die Glazz2D-Engine, mit den Texten je Sprache und den "
                        + "Texten, die noch keine Worte haben",
                "ja", "シーンごとに Glazz2D エンジン用の cutscene.json を一つ。言語ごとのテキストと、まだ言葉のないテキストの一覧付き");
    }

    /**
     * Writes the scene file and one table per language that has words.
     *
     * @param scene the scene
     * @return the files
     * @throws NullPointerException    if {@code scene} is {@code null}
     * @throws FormatRefusedException if the engine cannot play the scene; {@link #refusal(ExportedScene)} says why
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final ExportedScene scene) {
        Objects.requireNonNull(scene, "scene");
        final Optional<FormatRefusal> refusal = this.refusal(scene);
        if (refusal.isPresent()) {
            throw new FormatRefusedException(refusal.get());
        }
        final Map<String, Map<String, String>> texts = new LinkedHashMap<>();
        final ObjectNode root = NODES.objectNode();
        root.put("format", FORMAT);
        root.put("scene", scene.key());
        root.put("skippable", scene.scene().isSkippable());
        final ArrayNode cast = root.putArray("cast");
        scene.cast().forEach(member -> {
            final ObjectNode actor = cast.addObject().put("actor", member.key());
            if (member.stored().from().filter(CastStart::isWherever).isPresent()) {
                actor.put("start", "wherever");
            }
            member.start().ifPresent(spot -> actor.set("start", spot(spot)));
        });
        root.set("steps", steps(scene.steps(), texts));
        final Set<String> languages = new TreeSet<>();
        texts.values().forEach(words -> words.forEach((language, said) -> {
            if (!said.isBlank()) {
                languages.add(language);
            }
        }));
        final ArrayNode missing = root.putArray("missing");
        final Map<String, ObjectNode> tables = new TreeMap<>();
        texts.forEach((key, words) -> {
            final ArrayNode without = NODES.arrayNode();
            for (final String language : languages) {
                final String said = words.getOrDefault(language, "");
                if (said.isBlank()) {
                    without.add(language);
                } else {
                    tables.computeIfAbsent(language, Glazz2dSceneFormat::table).withObject("strings").put(key, said);
                }
            }
            if (!without.isEmpty() || languages.isEmpty()) {
                missing.addObject().put("text", key).put("empty", without.size() == languages.size())
                        .set("without", without);
            }
        });
        final FileSet.Builder files = FileSet.builder().text(SCENE_FILE, TreeText.json(root));
        tables.forEach((language, table) -> files.text("lang/" + language + ".json", TreeText.json(table)));
        return files.build();
    }

    /**
     * Starts the table of one language.
     *
     * @param language the language
     * @return the table without strings
     */
    @NotNull
    private static ObjectNode table(@NotNull final String language) {
        final ObjectNode table = NODES.objectNode().put("format", FORMAT).put("locale", language);
        table.putObject("strings");
        return table;
    }

    /**
     * Writes steps in order.
     *
     * @param steps the steps
     * @param texts the texts written so far, by key; the steps' texts are added
     * @return the nodes
     */
    @NotNull
    private static ArrayNode steps(@NotNull final List<ExportedStep> steps,
                                   @NotNull final Map<String, Map<String, String>> texts) {
        final ArrayNode nodes = NODES.arrayNode();
        for (final ExportedStep step : steps) {
            final SceneStep stored = step.stored();
            final ObjectNode node = nodes.addObject().put("id", step.id());
            stored.start().with().ifPresent(other -> node.put("with", other));
            stored.start().after().ifPresent(other -> node.put("after", other));
            if (stored.start().delay() > 0) {
                node.put("delay", stored.start().delay());
            }
            if (!stored.holds()) {
                node.put("async", true);
            }
            stored.length().ifPresent(millis -> node.put("length", millis));
            data(node, step, texts);
        }
        return nodes;
    }

    /**
     * Writes what a step does.
     *
     * @param node  the step's node
     * @param step  the step
     * @param texts the texts written so far, by key
     */
    private static void data(@NotNull final ObjectNode node, @NotNull final ExportedStep step,
                             @NotNull final Map<String, Map<String, String>> texts) {
        step.read(CoreSteps.WALK).ifPresent(walk -> {
            node.put("op", "move").put("actor", step.who(walk.who()).key()).set("to", at(step, walk.to()));
            walk.pace().ifPresent(pace -> node.put("speed", pace));
        });
        step.read(CoreSteps.LINE).ifPresent(line -> {
            node.put("op", "say");
            line.speaker().ifPresent(who -> node.put("actor", step.who(who).key()));
            node.put("text", text(step.text(), texts));
        });
        step.read(CoreSteps.CHOICE).ifPresent(choice -> {
            final ArrayNode cases = node.put("op", "branch").putArray("cases");
            for (final ExportedOutcome outcome : step.outcomes()) {
                final ObjectNode answer = cases.addObject().put("result", outcome.id());
                outcome.text().ifPresent(said -> answer.put("text", text(said, texts)));
                answer.put("once", choice.answers().stream().filter(offered -> offered.id().equals(outcome.id()))
                        .anyMatch(Answer::once));
                answer.set("set", changes(step, outcome.changes()));
                answer.set("steps", steps(outcome.steps(), texts));
            }
        });
        step.read(CoreSteps.WAIT).ifPresent(wait -> node.put("op", "wait").put("ms", wait.millis()));
        step.read(CoreSteps.CHANGE).ifPresent(change -> node.put("op", "set").set("set",
                changes(step, step.changes())));
        step.read(CoreSteps.END).ifPresent(end -> node.put("op", "end"));
        step.read(CoreSteps.PLACE).ifPresent(place -> {
            node.put("op", "spawn").put("actor", step.who(place.who()).key()).set("at", at(step, place.at()));
            place.facing().ifPresent(facing -> node.put("face", name(facing)));
        });
        step.read(CoreSteps.LEAVE).ifPresent(leave -> node.put("op", "remove")
                .put("actor", step.who(leave.who()).key()));
        step.read(CoreSteps.TURN).ifPresent(turn -> {
            node.put("op", "face").put("actor", step.who(turn.who()).key());
            turn.facing().ifPresent(facing -> node.put("dir", name(facing)));
            turn.toward().ifPresent(spot -> node.set("toward", at(step, spot)));
        });
        step.read(CoreSteps.CAMERA).ifPresent(camera -> {
            node.put("op", "camera");
            camera.to().ifPresent(spot -> node.set("to", at(step, spot)));
            camera.zoom().ifPresent(zoom -> node.put("scale", zoom));
        });
        step.read(CoreSteps.FADE).ifPresent(fade -> {
            node.put("op", "fade").put("to", fade.covers() ? "out" : "in");
            fade.color().ifPresent(color -> node.put("color", color));
        });
        step.read(CoreSteps.SHAKE).ifPresent(shake -> node.put("op", "shake").put("strength", shake.strength()));
        step.read(CoreSteps.BARS).ifPresent(bars -> node.put("op", "letterbox").put("on", bars.shown()));
        step.read(CoreSteps.SOUND_START).ifPresent(sound -> {
            node.put("op", "sound").put("channel", sound.channel()).put("file", sound.file().asset().toString())
                    .put("loop", sound.loops());
            if (sound.file().revision() != null) {
                node.put("revision", sound.file().revision());
            }
            sound.fade().ifPresent(millis -> node.put("fade_ms", millis));
            sound.volume().ifPresent(volume -> node.put("volume", volume));
        });
        step.read(CoreSteps.SOUND_STOP).ifPresent(stop -> node.put("op", "sound_stop").put("channel",
                stop.channel()));
    }

    /**
     * Keeps a text's words and returns its key.
     *
     * @param text  the text
     * @param texts the texts written so far, by key
     * @return the key
     */
    @NotNull
    private static String text(@NotNull final ExportedText text,
                               @NotNull final Map<String, Map<String, String>> texts) {
        texts.putIfAbsent(text.key(), text.texts());
        return text.key();
    }

    /**
     * Writes the changes of the world a step or an answer makes: flags and variables by their keys.
     *
     * @param step    the step
     * @param changes the changes
     * @return the nodes
     */
    @NotNull
    private static ArrayNode changes(@NotNull final ExportedStep step, @NotNull final List<SceneChange> changes) {
        final ArrayNode nodes = NODES.arrayNode();
        changes.stream().flatMap(change -> change.as(SceneChange.WORLD).stream()).forEach(effect -> {
            effect.as(Effect.FLAG).ifPresent(flag -> nodes.addObject().put("flag", step.keyOf(flag.flag()))
                    .put("to", flag.value()));
            effect.as(Effect.VARIABLE).ifPresent(variable -> {
                final ObjectNode node = nodes.addObject().put("variable", step.keyOf(variable.variable()))
                        .put("change", name(variable.change()));
                switch (variable.value()) {
                    case VariableValue.IntegerValue whole -> node.put("to", whole.value());
                    case VariableValue.DecimalValue decimal -> node.put("to", decimal.value());
                    case VariableValue.TextValue words -> node.put("to", words.value());
                }
            });
        });
        return nodes;
    }

    /**
     * Writes a place of a step.
     *
     * @param step the step
     * @param spot the place as stored
     * @return the node
     * @throws IllegalStateException if the place is not on the map; the target refuses such a scene
     */
    @NotNull
    private static ObjectNode at(@NotNull final ExportedStep step, @NotNull final Spot spot) {
        return spot(step.spot(spot).orElseThrow(() -> new IllegalStateException("The target refuses a place that"
                + " is gone")));
    }

    /**
     * Writes a place on a map: the map's id, the cell and the place's name where it has one.
     *
     * @param spot the place
     * @return the node
     * @throws IllegalStateException if the place lies between cells; the target refuses such a scene
     */
    @NotNull
    private static ObjectNode spot(@NotNull final ExportedSpot spot) {
        final ObjectNode node = NODES.objectNode().put("map", spot.map().id());
        final var cell = spot.cell().orElseThrow(() -> new IllegalStateException("The target refuses a place"
                + " between cells"));
        node.putArray("cell").add(cell.x()).add(cell.y());
        spot.place().ifPresent(place -> node.put("place", place));
        return node;
    }

    /**
     * Returns a constant's name as the files spell it.
     *
     * @param constant the constant
     * @return its name in lower case
     */
    @NotNull
    private static String name(@NotNull final Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Names the format.
     *
     * @return the name
     */
    @NotNull
    @Override
    public String toString() {
        return "Glazz2dSceneFormat";
    }
}
