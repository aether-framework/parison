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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.check.Severity;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * What the open format says about a scene beside the check: what it writes differently from how a game would read a
 * finished scene. Each note names the steps it is about, so nothing is left out unsaid.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum ExportNote {

    /**
     * No module of the project knows the kind of a step.
     */
    KIND_UNKNOWN("kind-unknown", Severity.WARNING,
            "No module turned on in the project knows this kind of step. Its data is written as stored; what it "
                    + "changes is unknown.",
            "Kein eingeschaltetes Modul des Projekts kennt diese Art von Schritt. Seine Daten werden so "
                    + "geschrieben, wie sie gespeichert sind; was er verändert, ist unbekannt.",
            "このプロジェクトで有効なモジュールはこの種類のステップを知りません。データは保存されたまま書き出され、何が変わるかは不明です。"),

    /**
     * A step lies in a step or an answer that does not lead to it.
     */
    STEP_LOST("step-lost", Severity.WARNING,
            "This step lies in a step or an answer that does not lead to it, so it never plays. It is written apart, "
                    + "under \"lost\".",
            "Dieser Schritt liegt in einem Schritt oder einer Antwort, die nicht zu ihm führt, und spielt deshalb "
                    + "nie. Er wird gesondert unter \"lost\" geschrieben.",
            "このステップは、そこへ至らないステップまたは選択肢の中にあるため、再生されません。「lost」の下に別に書き出されます。"),

    /**
     * A text has no words yet.
     */
    TEXT_MISSING("text-missing", Severity.WARNING,
            "A text of this step has no words yet. Its key is written, the words are not.",
            "Ein Text dieses Schritts hat noch keine Worte. Sein Schlüssel wird geschrieben, die Worte nicht.",
            "このステップのテキストにはまだ言葉がありません。キーは書き出されますが、言葉は書き出されません。"),

    /**
     * What a step changes is not known when the scene is exported.
     */
    CHANGES_UNKNOWN("changes-unknown", Severity.INFO,
            "What this step changes depends on the moment it plays, its module does not say, or the step is not "
                    + "finished. The export writes \"unknown\" in its place.",
            "Was dieser Schritt verändert, hängt vom Moment ab, in dem er spielt, sein Modul sagt es nicht, oder der "
                    + "Schritt ist nicht fertig. Der Export schreibt an dieser Stelle \"unknown\".",
            "このステップが何を変えるかは、再生される瞬間に依存するか、モジュールが示していないか、ステップが未完成です。"
                    + "書き出しでは「unknown」と記されます。");

    /**
     * The code in the export.
     */
    @NotNull
    private final String code;

    /**
     * How serious the note is.
     */
    @NotNull
    private final Severity severity;

    /**
     * The message in English.
     */
    @NotNull
    private final String english;

    /**
     * The message in German.
     */
    @NotNull
    private final String german;

    /**
     * The message in Japanese.
     */
    @NotNull
    private final String japanese;

    /**
     * Creates a note.
     *
     * @param code     the code
     * @param severity how serious it is
     * @param english  the message in English
     * @param german   the message in German
     * @param japanese the message in Japanese
     */
    ExportNote(@NotNull final String code, @NotNull final Severity severity, @NotNull final String english,
               @NotNull final String german, @NotNull final String japanese) {
        this.code = code;
        this.severity = severity;
        this.english = english;
        this.german = german;
        this.japanese = japanese;
    }

    /**
     * Returns the code in the export.
     *
     * @return the code, such as {@code kind-unknown}
     */
    @NotNull
    String code() {
        return this.code;
    }

    /**
     * Returns how serious the note is.
     *
     * @return the severity
     */
    @NotNull
    Severity severity() {
        return this.severity;
    }

    /**
     * Returns the message.
     *
     * @return the message in English, German and Japanese
     */
    @NotNull
    LocalizedText message() {
        return LocalizedText.of(this.english, Map.of("de", this.german, "ja", this.japanese));
    }
}
