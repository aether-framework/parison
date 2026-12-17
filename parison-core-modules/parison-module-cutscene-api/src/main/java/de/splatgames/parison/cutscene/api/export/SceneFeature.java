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

package de.splatgames.parison.cutscene.api.export;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * What a scene may need of an engine beside its kinds of steps. Later versions add features; a target that does not
 * know one does not support it, and Parison refuses scenes that need it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum SceneFeature {

    /**
     * A step starts with another one or when that one ends: {@code SceneStep.start()} names a step.
     */
    TOGETHER("Steps at the same time", "Schritte gleichzeitig", "同時に進むステップ"),

    /**
     * A step starts later: {@code StepStart.delay()}.
     */
    DELAY("A delayed start", "Verzögerter Beginn", "開始の遅れ"),

    /**
     * The scene goes on while a step still runs: {@code SceneStep.holds()} is {@code false}.
     */
    GOES_ON("Going on while a step still runs", "Weiter, während ein Schritt noch läuft", "ステップの途中で先へ進む"),

    /**
     * Somebody set how long a step takes: {@code SceneStep.length()}.
     */
    EXACT_LENGTH("A set length", "Festgelegte Dauer", "指定された長さ"),

    /**
     * A step plays only under a condition: {@code SceneStep.when()}.
     */
    STEP_CONDITION("A step with a condition", "Schritt mit Bedingung", "条件付きのステップ"),

    /**
     * An answer is offered, or another outcome taken, only under a condition: {@code ExportedOutcome.when()}.
     */
    ANSWER_CONDITION("An answer with a condition", "Antwort mit Bedingung", "条件付きの選択肢"),

    /**
     * An answer or another outcome changes the world: {@code ExportedOutcome.changes()}.
     */
    ANSWER_CHANGES("An answer that changes something", "Antwort, die etwas ändert", "何かを変える選択肢"),

    /**
     * The scene plays in another time or world: {@code Scene.world()}.
     */
    ANOTHER_TIME("Another time", "Eine andere Zeit", "別の時間"),

    /**
     * The player must not skip the scene: {@code Scene.isSkippable()} is {@code false}.
     */
    NO_SKIP("No skipping", "Nicht überspringbar", "スキップ禁止"),

    /**
     * Somebody walks to somebody: the spot is {@code Spot.NEAR}.
     */
    NEAR("Walking to somebody", "Zu jemandem gehen", "誰かのそばへ歩く"),

    /**
     * Somebody walks at a set pace: {@code Walk.pace()}.
     */
    PACE("A set pace", "Festgelegtes Tempo", "指定された速さ"),

    /**
     * A walk has its own rule for a blocked way: {@code Walk.blocked()}.
     */
    BLOCKED_RULE("A rule for a blocked way", "Regel für einen versperrten Weg", "道がふさがれた時の決まり"),

    /**
     * Somebody makes a face while they speak: {@code Line.expression()}.
     */
    EXPRESSION("A facial expression", "Gesichtsausdruck", "表情"),

    /**
     * A line has a recording: {@code Line.voice()}.
     */
    VOICE("A voice recording", "Sprachaufnahme", "ボイス"),

    /**
     * Figures walk behind or on a chosen layer: {@code Scene.depth()} and {@code ExportedSpot.layer()}.
     */
    FIGURE_LAYER("A layer for figures", "Ebene für Figuren", "人物のレイヤー"),

    /**
     * Somebody has another look than usual: {@code CastMember.look()}.
     */
    LOOK("Another look", "Anderes Aussehen", "別の見た目"),

    /**
     * Something else than the game's code starts the scene: {@code Scene.trigger()} with another kind than
     * {@code named}, or with a condition.
     */
    TRIGGER("What starts the scene", "Auslöser der Szene", "シーンの開始条件"),

    /**
     * The scene plays only once: {@code SceneTrigger.isOnce()}.
     */
    ONCE("Playing only once", "Nur einmal abspielen", "一度だけ再生"),

    /**
     * Somebody starts at a spot: {@code ExportedCastMember.start()}.
     */
    START_PLACES("Where somebody starts", "Wo jemand zu Beginn steht", "開始時の位置"),

    /**
     * Somebody starts where their day has them: {@code CastStart.isByDay()}.
     */
    START_BY_DAY("Starting where the day has them", "Beginn nach Tagesablauf", "日課に合わせた開始位置"),

    /**
     * Somebody goes back to their day afterward: {@code CastMember.goesBack()}.
     */
    AFTERWARD("Going back to the day afterward", "Danach zurück in den Tagesablauf", "終了後に日課へ戻る");

    /**
     * The English title.
     */
    @NotNull
    private final String english;

    /**
     * The German title.
     */
    @NotNull
    private final String german;

    /**
     * The Japanese title.
     */
    @NotNull
    private final String japanese;

    /**
     * Creates a feature.
     *
     * @param english  the English title
     * @param german   the German title
     * @param japanese the Japanese title
     */
    SceneFeature(@NotNull final String english, @NotNull final String german, @NotNull final String japanese) {
        this.english = english;
        this.german = german;
        this.japanese = japanese;
    }

    /**
     * Returns what the feature is called.
     *
     * @return the title
     */
    @NotNull
    public LocalizedText title() {
        return LocalizedText.of(this.english, Map.of("de", this.german, "ja", this.japanese));
    }
}
