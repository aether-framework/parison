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

package de.splatgames.parison.dialog.export;

import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The words a screenplay is framed with, in the language of its file.
 *
 * @param cast       the label before the cast
 * @param player     how the player is named
 * @param nobody     how a speaker nobody chose, or one who left the cast, is named
 * @param untoldIn   the note for a text not written in this language, {@code %s} being the language's name
 * @param untold     the note for a text not written in any language
 * @param chooses    the label before the answers of a choice
 * @param onlyIf     the tag of an answer or way that is offered only under a condition
 * @param once       the tag of an answer offered only once
 * @param remembers  the note of several changes, {@code %d} being how many
 * @param rememberOne the note of a single change
 * @param when       the label of the way taken when a condition holds
 * @param otherwise  the label of the way taken when it does not
 * @param goesOn     the note of a jump, {@code %s} being where it goes on
 * @param scene      the note of a cutscene
 * @param end        the note of the end
 * @param unknown    the note of a step this server cannot show
 * @param aside      the heading of the steps without a place
 * @param loose      the heading of the texts no step shows, such as those of steps that are gone
 * @param quote      the opening and closing quotation marks, in this order
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ScreenplayWords(@NotNull String cast, @NotNull String player, @NotNull String nobody,
                       @NotNull String untoldIn, @NotNull String untold, @NotNull String chooses,
                       @NotNull String onlyIf, @NotNull String once, @NotNull String remembers,
                       @NotNull String rememberOne, @NotNull String when, @NotNull String otherwise,
                       @NotNull String goesOn,
                       @NotNull String scene, @NotNull String end, @NotNull String unknown,
                       @NotNull String aside, @NotNull String loose, @NotNull String quote) {

    /**
     * The words by language tag.
     */
    @NotNull
    private static final Map<String, ScreenplayWords> ALL = Map.of(
            "en", new ScreenplayWords("Cast", "The player", "Unknown speaker", "not written in %s yet",
                    "not written yet", "The player chooses", "only under a condition", "only once",
                    "the game remembers %d changes", "the game remembers one change",
                    "If the condition holds", "Otherwise", "Goes on at %s",
                    "A cutscene plays.", "The conversation ends.", "A step this server cannot show.",
                    "Without a place", "Other texts", "“”"),
            "de", new ScreenplayWords("Besetzung", "Der Spieler", "Unbekannter Sprecher",
                    "noch nicht auf %s geschrieben", "noch nicht geschrieben", "Der Spieler wählt",
                    "nur unter einer Bedingung", "nur einmal", "das Spiel merkt sich %d Änderungen",
                    "das Spiel merkt sich eine Änderung",
                    "Wenn die Bedingung gilt", "Sonst", "Weiter bei %s", "Eine Zwischensequenz läuft.",
                    "Das Gespräch endet.", "Ein Schritt, den dieser Server nicht zeigen kann.", "Ohne Platz",
                    "Weitere Texte", "„“"),
            "ja", new ScreenplayWords("登場人物", "プレイヤー", "不明な話者", "%sではまだ書かれていません",
                    "まだ書かれていません", "プレイヤーの選択", "条件付き", "一度だけ", "ゲームが%d件の変化を記憶します",
                    "ゲームが1件の変化を記憶します",
                    "条件を満たすとき", "それ以外", "%sへ続く", "カットシーンが流れます。", "会話が終わります。",
                    "このサーバーでは表示できないステップです。", "配置のないステップ", "その他のテキスト",
                    "「」"));

    /**
     * Returns the words for a language, English for a language they are not written in.
     *
     * @param language the language tag of the file
     * @return the words
     */
    @NotNull
    static ScreenplayWords in(@NotNull final String language) {
        return ALL.getOrDefault(language, ALL.get("en"));
    }

    /**
     * Returns the name of a language in the language of the file.
     *
     * @param language the language tag to name
     * @param file     the language tag of the file
     * @return the name, or the tag if the platform does not know it
     */
    @NotNull
    static String language(@NotNull final String language, @NotNull final String file) {
        final String name = Locale.forLanguageTag(language).getDisplayName(Locale.forLanguageTag(file));
        return name.isBlank() ? language : name;
    }

    /**
     * Quotes words.
     *
     * @param words the words
     * @return the words in quotation marks
     */
    @NotNull
    String quoted(@NotNull final String words) {
        return this.quote.charAt(0) + words + this.quote.charAt(1);
    }

    /**
     * Returns the note of how many changes the game remembers.
     *
     * @param count how many changes, at least one
     * @return the note
     */
    @NotNull
    String remembering(final int count) {
        return count == 1 ? this.rememberOne : this.remembers.formatted(count);
    }
}
