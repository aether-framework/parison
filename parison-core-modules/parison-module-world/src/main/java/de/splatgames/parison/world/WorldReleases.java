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
package de.splatgames.parison.world;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.release.ChangeKind;
import org.jetbrains.annotations.NotNull;

/**
 * The release notes of the World module: what a project gains from a world with its own calendar, its flags and
 * variables and the conditions that read them, told as a story.
 *
 * <p>{@link WorldModule#define(ModuleSpec)} calls {@link #declare(ModuleSpec)}, so the history grows here and not in
 * the module's declaration. Each release has a method of its own, newest first; every text is written in English,
 * German and Japanese, which the module's test asserts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorldReleases {

    /**
     * The area of the calendar and the game clock.
     */
    @NotNull
    static final String CALENDAR = "calendar";

    /**
     * The area of flags, variables and the conditions that read them.
     */
    @NotNull
    static final String CONDITIONS = "conditions";

    /**
     * Not instantiated.
     */
    private WorldReleases() {
    }

    /**
     * Declares the areas and every release of the module, newest first.
     *
     * @param module the module's specification
     */
    static void declare(@NotNull final ModuleSpec module) {
        module.area(CALENDAR).name("Calendar and clock").name("de", "Kalender und Uhr").name("ja", "暦と時計");
        module.area(CONDITIONS).name("Flags and conditions").name("de", "Schalter und Bedingungen")
                .name("ja", "フラグと条件");
        declareFirst(module);
    }

    /**
     * Declares release 0.1.0: one world per project, with its calendar, its flags and variables, the conditions that
     * read them and a game clock everyone shares.
     *
     * @param module the module's specification
     */
    private static void declareFirst(@NotNull final ModuleSpec module) {
        module.release("0.1.0")
                .on("2026-12-18")
                .headline("Give your game a calendar it can live by")
                .headline("de", "Gib deinem Spiel einen Kalender, nach dem es lebt")
                .headline("ja", "ゲームに、それが従って動く暦を")
                .lead("Say when a day starts, which seasons there are and what the game remembers, then ask the "
                            + "world what holds right now.")
                .lead("de", "Sag, wann ein Tag beginnt, welche Jahreszeiten es gibt und was sich das Spiel merkt, und "
                            + "frag die Welt, was gerade gilt.")
                .lead("ja", "一日の始まり、季節、ゲームが覚えておくことを決めて、今何が成り立つかをワールドに尋ねられます。")
                .highlight("calendar")
                    .title("A calendar of your own")
                    .title("de", "Ein eigener Kalender")
                    .title("ja", "自分だけの暦")
                    .text("Answer a few questions: when is it day, which week days and seasons or months are there. "
                                + "Days may run past midnight, and a clock lets you try it out.")
                    .text("de", "Beantworte ein paar Fragen: Wann ist es Tag, welche Wochentage und Jahreszeiten oder "
                                + "Monate gibt es. Tage dürfen über Mitternacht gehen, eine Uhr lässt dich es "
                                + "ausprobieren.")
                    .text("ja", "いくつかの質問に答えるだけです：いつが昼か、どんな曜日と季節や月があるか。一日は真夜中を越えてもよく、時計で試せます。")
                    .in(CALENDAR)
                .and()
                .feature(ChangeKind.NEW, "conditions")
                    .title("Conditions that explain themselves")
                    .title("de", "Bedingungen, die sich erklären")
                    .title("ja", "理由がわかる条件")
                    .text("Combine time, week day, season, flags, variables and places into conditions. Would it hold "
                                + "right now? The answer says why.")
                    .text("de", "Kombiniere Zeit, Wochentag, Jahreszeit, Schalter, Variablen und Orte zu Bedingungen. "
                                + "Würde es jetzt gelten? Die Antwort sagt, warum.")
                    .text("ja", "時刻、曜日、季節、フラグ、変数、場所を組み合わせて条件を作れます。今成り立つか？答えには理由が添えられます。")
                    .in(CONDITIONS)
                .and()
                .feature(ChangeKind.NEW, "game-clock")
                    .title("A game clock on the map")
                    .title("de", "Eine Spieluhr auf der Karte")
                    .title("ja", "マップ上のゲーム時計")
                    .text("Set the game clock in a map's view settings and see the hour in its status bar. Every "
                                + "preview that follows the clock follows it with you.")
                    .text("de", "Stell die Spieluhr in den Ansichtseinstellungen einer Karte und sieh die Stunde in "
                                + "ihrer Statusleiste. Jede Vorschau, die der Uhr folgt, folgt ihr mit dir.")
                    .text("ja", "マップの表示設定でゲーム時計を合わせ、ステータスバーで時刻を確認できます。時計に従うプレビューはすべて一緒に動きます。")
                    .in(CALENDAR)
                .and()
                .feature(ChangeKind.NEW, "flags-and-variables")
                    .title("Flags and variables")
                    .title("de", "Schalter und Variablen")
                    .title("ja", "フラグと変数")
                    .text("Declare what the game remembers, each with a type, a description and a start value, so "
                                + "everyone means the same flag.")
                    .text("de", "Lege fest, was sich das Spiel merkt, jeweils mit Typ, Beschreibung und Startwert, "
                                + "damit alle denselben Schalter meinen.")
                    .text("ja", "ゲームが覚えておくものを、型、説明、初期値とともに宣言できます。全員が同じフラグを指すようになります。")
                    .in(CONDITIONS)
                .and()
                .feature(ChangeKind.NEW, "variants-follow")
                    .title("Maps that follow the world")
                    .title("de", "Karten, die der Welt folgen")
                    .title("ja", "ワールドに従うマップ")
                    .text("Choose which map variants follow the world: the season, the week day, a flag, or an "
                                + "input another module adds, such as the weather.")
                    .text("de", "Wähle, welche Kartenvarianten der Welt folgen: der Jahreszeit, dem Wochentag, einem "
                                + "Schalter oder einer Eingabe eines anderen Moduls, etwa dem Wetter.")
                    .text("ja", "どのマップバリアントがワールドに従うかを選べます：季節、曜日、フラグ、または天気のような他のモジュールの入力。")
                    .in(CALENDAR)
                .and()
                .entry(ChangeKind.NEW, "calendar-presets")
                    .title("Start from a known calendar")
                    .title("de", "Mit einem bekannten Kalender beginnen")
                    .title("ja", "おなじみの暦から始める")
                    .text("Start from a plain calendar or one another module brings, and change what you need.")
                    .text("de", "Beginne mit einem schlichten Kalender oder einem, den ein anderes Modul mitbringt, "
                                + "und ändere, was du brauchst.")
                    .text("ja", "シンプルな暦や他のモジュールが用意した暦から始め、必要なところだけ変えられます。")
                    .in(CALENDAR)
                .and()
                .entry(ChangeKind.NEW, "agent-tools")
                    .title("Agent tools")
                    .title("de", "Agenten-Werkzeuge")
                    .title("ja", "エージェント用ツール")
                    .text("Agents connected to Parison can read the calendar and the state of a game day, and change "
                            + "which flags and variables there are.")
                    .text("de", "Mit Parison verbundene Agenten können den Kalender und den Stand eines Spieltags "
                                + "lesen und ändern, welche Schalter und Variablen es gibt.")
                    .text("ja", "Parison に接続したエージェントは、暦とゲーム内の一日の状態を読み、どのフラグと変数があるかを変更できます。")
                    .in(CONDITIONS);
    }
}
