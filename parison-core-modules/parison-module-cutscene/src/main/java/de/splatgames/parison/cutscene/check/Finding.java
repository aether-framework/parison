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

package de.splatgames.parison.cutscene.check;

import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.Severity;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;

/**
 * Everything the scene check can find, with its code, how bad it is and what it says in English, German and
 * Japanese.
 *
 * <p>A text may hold {@code %s} for the numbers of the finding; they are written the way each language writes them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum Finding {

    /**
     * A flag of the world was deleted.
     */
    FLAG_GONE("flag-gone", Severity.ERROR,
            "A condition or a change here uses a flag that was deleted. Choose another flag.",
            "Eine Bedingung oder Änderung hier nutzt einen Schalter, den es nicht mehr gibt. Wähle einen anderen "
                    + "Schalter.",
            "ここの条件または変更は、削除されたフラグを使っています。別のフラグを選んでください。"),

    /**
     * A variable of the world was deleted.
     */
    VARIABLE_GONE("variable-gone", Severity.ERROR,
            "A condition or a change here uses a variable that was deleted. Choose another variable.",
            "Eine Bedingung oder Änderung hier nutzt eine Variable, die es nicht mehr gibt. Wähle eine andere "
                    + "Variable.",
            "ここの条件または変更は、削除された変数を使っています。別の変数を選んでください。"),

    /**
     * The character of a cast member was deleted.
     */
    CHARACTER_GONE("character-gone", Severity.ERROR,
            "This character was deleted. Choose another character or take them out of the cast.",
            "Diese Figur gibt es nicht mehr. Wähle eine andere Figur oder nimm sie aus der Besetzung.",
            "このキャラクターは削除されました。別のキャラクターを選ぶか、出演者から外してください。"),

    /**
     * A step names somebody who is not in the cast.
     */
    CAST_MISSING("cast-missing", Severity.ERROR,
            "This step names somebody who is not in the cast: %s. Add them to the cast or choose somebody else.",
            "Dieser Schritt nennt jemanden, der nicht in der Besetzung ist: %s. Nimm ihn in die Besetzung auf oder "
                    + "wähle jemand anderen.",
            "このステップは出演者にいない人を指しています：%s。出演者に加えるか、別の人を選んでください。"),

    /**
     * A map was deleted.
     */
    MAP_GONE("map-gone", Severity.ERROR,
            "This uses a map that was deleted. Choose another map.",
            "Hier wird eine Karte genutzt, die es nicht mehr gibt. Wähle eine andere Karte.",
            "ここでは削除されたマップを使っています。別のマップを選んでください。"),

    /**
     * A place on a map was deleted.
     */
    PLACE_GONE("place-gone", Severity.ERROR,
            "This uses a place that is no longer on its map. Choose another place.",
            "Hier wird ein Ort genutzt, den es auf seiner Karte nicht mehr gibt. Wähle einen anderen Ort.",
            "ここではマップから消えた場所を使っています。別の場所を選んでください。"),

    /**
     * A step leaves something it needs empty.
     */
    UNFINISHED("step-unfinished", Severity.WARNING,
            "This step is not finished: %s still needs to be filled in.",
            "Dieser Schritt ist noch nicht fertig: %s fehlt noch.",
            "このステップはまだ完成していません：%sが未入力です。"),

    /**
     * The module of a step is off or missing.
     */
    MODULE_OFF("module-off", Severity.WARNING,
            "This step belongs to a module that is switched off or missing, so it cannot be checked or played.",
            "Dieser Schritt gehört zu einem Modul, das ausgeschaltet ist oder fehlt. Er kann weder geprüft noch "
                    + "abgespielt werden.",
            "このステップは無効または存在しないモジュールのものなので、確認も再生もできません。"),

    /**
     * The module of a step cannot read it.
     */
    MODULE_CANNOT_READ("module-cannot-read", Severity.WARNING,
            "The module of this step cannot read it: it was stored by a newer version, or it is damaged.",
            "Das Modul dieses Schritts kann ihn nicht lesen: Er stammt von einer neueren Version oder ist beschädigt.",
            "このステップはモジュールが読み込めません。新しいバージョンで保存されたか、壊れています。"),

    /**
     * Nobody can tell what a step changes, so skipping may not give what watching gives.
     */
    SKIP_UNKNOWN("skip-unknown", Severity.WARNING,
            "Nobody can tell what this step changes, so skipping the scene may leave the game different from "
                    + "watching it. Check that the game does the same when the scene is skipped.",
            "Was dieser Schritt ändert, lässt sich nicht sagen. Wer die Szene überspringt, kann also ein anderes "
                    + "Spiel vorfinden als wer sie ansieht. Prüfe, dass das Spiel beim Überspringen dasselbe tut.",
            "このステップが何を変えるか分からないため、スキップすると視聴した場合と違う状態になるかもしれません。"
                    + "スキップ時にもゲームが同じ処理をするか確認してください。"),

    /**
     * Not every way through the scene could be followed.
     */
    WAYS_UNCHECKED("ways-unchecked", Severity.INFO,
            "This scene has too many ways through it to follow them all, so not every step could be checked.",
            "Diese Szene hat zu viele Wege, um allen zu folgen. Nicht jeder Schritt konnte geprüft werden.",
            "このシーンは分岐が多すぎてすべてを追えないため、一部のステップは確認できませんでした。"),

    /**
     * A step never plays.
     */
    NEVER_PLAYS("never-plays", Severity.WARNING,
            "This step never plays: no way through the scene reaches it.",
            "Dieser Schritt wird nie gespielt: Kein Weg durch die Szene führt zu ihm.",
            "このステップは再生されません：どの分岐もここに届きません。"),

    /**
     * A step lies in a step that is gone.
     */
    NO_PLACE("no-place", Severity.WARNING,
            "This step lies in a step that is gone, so it never plays. Move it into the scene again.",
            "Dieser Schritt liegt in einem Schritt, den es nicht mehr gibt, und wird deshalb nie gespielt. Schiebe "
                    + "ihn wieder in die Szene.",
            "このステップは削除されたステップの中にあるため、再生されません。シーンの中に戻してください。"),

    /**
     * A scene that can start again adds to a number each time.
     */
    ADDS_AGAIN("adds-again", Severity.WARNING,
            "This step adds to a number, and the scene can start again, so it adds again each time. Let the scene "
                    + "play only once or set the number instead.",
            "Dieser Schritt zählt etwas hoch, und die Szene kann erneut starten. Dann zählt er jedes Mal wieder "
                    + "hoch. Lass die Szene nur einmal spielen oder setze den Wert stattdessen.",
            "このステップは数値を加算しますが、シーンは何度も始まるため、そのたびに加算されます。"
                    + "シーンを一度だけにするか、値を設定してください。"),

    /**
     * There was more to work out than the check can do.
     */
    TOO_LARGE("too-large", Severity.INFO,
            "This scene is too large to follow every way through it, so the steps were checked one by one.",
            "Diese Szene ist zu groß, um jedem Weg zu folgen. Die Schritte wurden einzeln geprüft.",
            "このシーンは大きすぎてすべての分岐を追えないため、ステップを一つずつ確認しました。"),

    /**
     * A step flashes too often, alone or together with what runs at the same time.
     */
    FLASHING("flashing", Severity.WARNING,
            "This flashes up to %s times within one second over %s %% of the picture, counting what runs at the "
                    + "same time. More than three flashes a second can cause seizures: make it slower, smaller or "
                    + "softer, or warn your players.",
            "Hier blitzt es bis zu %s-mal in einer Sekunde über %s %% des Bildes, mit allem, was gleichzeitig "
                    + "läuft. Mehr als drei Blitze pro Sekunde können Anfälle auslösen: Mach es langsamer, kleiner "
                    + "oder sanfter, oder warne deine Spieler.",
            "同時に再生されるものを含め、1秒間に最大%s回、画面の%s %%が点滅します。"
                    + "1秒に3回を超える点滅は発作を起こすおそれがあります。遅く、小さく、または穏やかにするか、"
                    + "プレイヤーに警告してください。"),

    /**
     * A step flashes red too often.
     */
    RED_FLASHING("red-flashing", Severity.WARNING,
            "This flashes to or from a saturated red up to %s times within one second over %s %% of the picture, "
                    + "counting what runs at the same time. Red flashes can cause seizures even when they are not "
                    + "bright: make them slower, smaller or less red.",
            "Hier blitzt es bis zu %s-mal in einer Sekunde von oder zu kräftigem Rot über %s %% des Bildes, mit "
                    + "allem, was gleichzeitig läuft. Rote Blitze können auch ohne große Helligkeit Anfälle auslösen: "
                    + "Mach sie langsamer, kleiner oder weniger rot.",
            "同時に再生されるものを含め、1秒間に最大%s回、画面の%s %%が鮮やかな赤へ、または赤から点滅します。"
                    + "赤い点滅は明るくなくても発作を起こすおそれがあります。遅く、小さく、または赤を弱めてください。"),

    /**
     * There are more findings than are shown.
     */
    MORE("more-problems", Severity.INFO,
            "There are more problems in this scene than are shown here. Fix these first.",
            "Diese Szene hat noch mehr Probleme, als hier stehen. Behebe zuerst diese.",
            "このシーンにはここに表示されている以上の問題があります。まずこれらを直してください。");

    /**
     * The code.
     */
    @NotNull
    private final String code;

    /**
     * How bad it is.
     */
    @NotNull
    private final Severity severity;

    /**
     * The English text.
     */
    @NotNull
    private final String en;

    /**
     * The German text.
     */
    @NotNull
    private final String de;

    /**
     * The Japanese text.
     */
    @NotNull
    private final String ja;

    /**
     * Creates a finding.
     *
     * @param code     the code
     * @param severity how bad it is
     * @param en       the English text
     * @param de       the German text
     * @param ja       the Japanese text
     */
    Finding(@NotNull final String code, @NotNull final Severity severity, @NotNull final String en,
            @NotNull final String de, @NotNull final String ja) {
        this.code = code;
        this.severity = severity;
        this.en = en;
        this.de = de;
        this.ja = ja;
    }

    /**
     * Returns the code.
     *
     * @return the code
     */
    @NotNull
    String code() {
        return this.code;
    }

    /**
     * Returns the problem at a place.
     *
     * @param place  where it is
     * @param values the numbers or names the text holds
     * @return the problem in three languages
     */
    @NotNull
    Problem at(@NotNull final Place place, @NotNull final Object... values) {
        final String message = String.format(Locale.ENGLISH, this.en, in("en", values));
        final Problem problem = switch (this.severity) {
            case ERROR -> Problem.error(this.code, place, message);
            case WARNING -> Problem.warning(this.code, place, message);
            case INFO -> Problem.info(this.code, place, message);
        };
        return problem.translated("de", String.format(Locale.GERMAN, this.de, in("de", values)))
                .translated("ja", String.format(Locale.JAPANESE, this.ja, in("ja", values)));
    }

    /**
     * Returns the values in one language.
     *
     * @param language the language tag
     * @param values   the values; those that are {@link Localized} are asked for the language
     * @return the values to write
     */
    @NotNull
    private static Object[] in(@NotNull final String language, @NotNull final Object... values) {
        final Object[] written = values.clone();
        for (int index = 0; index < written.length; index++) {
            if (written[index] instanceof final Localized localized) {
                written[index] = localized.in(language);
            }
        }
        return written;
    }

    /**
     * A value that reads differently in each language, such as the names of fields.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Localized {

        /**
         * Returns the value in a language.
         *
         * @param language the language tag
         * @return the text
         */
        @NotNull
        String in(@NotNull final String language);
    }
}
