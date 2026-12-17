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
package de.splatgames.parison.npc;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.release.ChangeKind;
import org.jetbrains.annotations.NotNull;

/**
 * The release notes of the Characters module: what a team gains from a cast of characters who look, live and speak in
 * its game, told as a story.
 *
 * <p>{@link NpcModule#define(ModuleSpec)} calls {@link #declare(ModuleSpec)}, so the history grows here and not in the
 * module's declaration. Each release has a method of its own, newest first; every text is written in English, German
 * and Japanese, which the module's test asserts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NpcReleases {

    /**
     * The area of the cast, its characters and archetypes.
     */
    @NotNull
    static final String CAST = "cast";

    /**
     * The area of how characters look.
     */
    @NotNull
    static final String LOOKS = "looks";

    /**
     * The area of where characters are and what they do over a day.
     */
    @NotNull
    static final String DAYS = "days";

    /**
     * The area of what leaves the project: exports and agents.
     */
    @NotNull
    static final String SHARING = "sharing";

    /**
     * Not instantiated.
     */
    private NpcReleases() {
    }

    /**
     * Declares the areas and every release of the module, newest first.
     *
     * @param module the module's specification
     */
    static void declare(@NotNull final ModuleSpec module) {
        module.area(CAST).name("Cast").name("de", "Besetzung").name("ja", "キャスト");
        module.area(LOOKS).name("Looks").name("de", "Aussehen").name("ja", "見た目");
        module.area(DAYS).name("Days and places").name("de", "Tage und Orte").name("ja", "一日と場所");
        module.area(SHARING).name("Export and agents").name("de", "Export und Agenten")
                .name("ja", "書き出しとエージェント");
        declareFirst(module);
    }

    /**
     * Declares release 0.1.0: the cast and its archetypes, looks, days on the world's clock, characters on the map,
     * their texts in every language, relations and exports.
     *
     * @param module the module's specification
     */
    private static void declareFirst(@NotNull final ModuleSpec module) {
        module.release("0.1.0")
                .on("2026-12-18")
                .headline("Characters who look, live and speak in your game")
                .headline("de", "Figuren, die in deinem Spiel aussehen, leben und sprechen")
                .headline("ja", "ゲームの中で姿を持ち、暮らし、話すキャラクター")
                .lead("Build your cast in one place: who they are, how they look, where they are at any hour, and "
                            + "what they say in every language.")
                .lead("de", "Bau deine Besetzung an einem Ort: wer sie sind, wie sie aussehen, wo sie zu jeder "
                            + "Stunde sind und was sie in jeder Sprache sagen.")
                .lead("ja", "キャストを一か所で作れます：誰なのか、どんな見た目か、どの時間にどこにいるか、各言語で何を話すか。")
                .highlight("cast")
                    .title("Your whole cast at a glance")
                    .title("de", "Deine ganze Besetzung auf einen Blick")
                    .title("ja", "キャスト全員をひと目で")
                    .text("See every character with face, name and role, where each one is right now on the game "
                                + "clock, and what needs attention.")
                    .text("de", "Sieh jede Figur mit Gesicht, Name und Rolle, wo sie gerade auf der Spieluhr ist und "
                                + "was Aufmerksamkeit braucht.")
                    .text("ja", "すべてのキャラクターを顔、名前、役割とともに表示し、ゲーム時計の今どこにいるか、何に確認が必要かがわかります。")
                    .in(CAST)
                .and()
                .highlight("days")
                    .title("Days on the world's clock")
                    .title("de", "Tage nach der Uhr der Welt")
                    .title("ja", "ワールドの時計で動く一日")
                    .text("Plan a character's day by season, week day or flag. Say when they leave or arrive; the "
                                + "walk works out the rest, and the preview says why a plan applies.")
                    .text("de", "Plane den Tag einer Figur nach Jahreszeit, Wochentag oder Schalter. Sag, wann sie "
                                + "losgeht oder ankommt; den Rest rechnet der Weg aus, und die Vorschau sagt, warum.")
                    .text("ja", "季節、曜日、フラグごとにキャラクターの一日を計画できます。出発か到着の時刻を決めれば残りは道のりから求まり、プレビューがその予定の理由を示します。")
                    .in(DAYS)
                .and()
                .highlight("on-the-map")
                    .title("Characters on your maps")
                    .title("de", "Figuren auf deinen Karten")
                    .title("ja", "マップ上のキャラクター")
                    .text("Watch your cast move over the map as the clock runs, place them with a tool, and ask a "
                                + "place who stands here and who comes, and when.")
                    .text("de", "Sieh deine Besetzung über die Karte ziehen, während die Uhr läuft, platziere Figuren "
                                + "mit einem Werkzeug und frag einen Ort, wer hier steht und wer wann kommt.")
                    .text("ja", "時計が進むとキャストがマップ上を動きます。ツールで配置し、場所に「誰がここにいるか」「誰がいつ来るか」を尋ねられます。")
                    .in(DAYS)
                .and()
                .feature(ChangeKind.NEW, "looks")
                    .title("A look for everyone")
                    .title("de", "Ein Aussehen für jede Figur")
                    .title("ja", "全員に見た目を")
                    .text("Combine parts on a shared rig or use one sheet, pick palettes, lock what you like and try "
                                + "another look. The preview walks in every direction.")
                    .text("de", "Kombiniere Teile auf einem gemeinsamen Rig oder nimm ein Sheet, wähle Paletten, "
                                + "sperre, was dir gefällt, und probier ein anderes Aussehen. Die Vorschau läuft in "
                                + "jede Richtung.")
                    .text("ja", "共通のリグでパーツを組み合わせるか1枚のシートを使い、パレットを選び、気に入った所を固定して別の見た目を試せます。プレビューは全方向に歩きます。")
                    .in(LOOKS)
                .and()
                .feature(ChangeKind.NEW, "archetypes")
                    .title("Archetypes that stay alive")
                    .title("de", "Archetypen, die lebendig bleiben")
                    .title("ja", "生きているアーキタイプ")
                    .text("Build characters on an archetype. They inherit what you do not change, follow it when it "
                                + "changes, and never lose their own values without asking.")
                    .text("de", "Bau Figuren auf einem Archetyp auf. Sie erben, was du nicht änderst, folgen ihm, wenn "
                                + "er sich ändert, und verlieren nie ungefragt eigene Werte.")
                    .text("ja", "アーキタイプをもとにキャラクターを作れます。変えていない値は受け継ぎ、元の変更にも追従し、確認なしに独自の値を失うことはありません。")
                    .in(CAST)
                .and()
                .feature(ChangeKind.NEW, "texts")
                    .title("Names in every language")
                    .title("de", "Namen in jeder Sprache")
                    .title("ja", "すべての言語の名前")
                    .text("Type a character's name and description in place. They go to your translation tables, "
                                + "where translators find them like any other text.")
                    .text("de", "Tipp Name und Beschreibung einer Figur direkt ein. Sie landen in deinen "
                                + "Übersetzungstabellen, wo Übersetzer sie wie jeden anderen Text finden.")
                    .text("ja", "キャラクターの名前と説明はその場で入力できます。翻訳の表に入り、翻訳者は他のテキストと同じように見つけられます。")
                    .in(CAST)
                .and()
                .feature(ChangeKind.NEW, "relations")
                    .title("Relations and social life")
                    .title("de", "Beziehungen und Soziales")
                    .title("ja", "関係と社会生活")
                    .text("Record how characters relate, their birthdays, whether they can be romanced and which "
                                + "gifts they like, or switch the social side off.")
                    .text("de", "Halte fest, wie Figuren zueinander stehen, ihre Geburtstage, ob man sie umwerben kann "
                                + "und welche Geschenke sie mögen, oder schalte das Soziale ab.")
                    .text("ja", "キャラクター同士の関係、誕生日、恋愛できるか、好きな贈り物を記録できます。社会的な要素はオフにもできます。")
                    .in(CAST)
                .and()
                .feature(ChangeKind.NEW, "day-checks")
                    .title("Days that are checked")
                    .title("de", "Geprüfte Tage")
                    .title("ja", "チェックされる一日")
                    .text("Parison points out stops nobody can reach, walks that overlap, plans that never apply and "
                                + "animations that are missing.")
                    .text("de", "Parison zeigt Halte, die niemand erreicht, Wege, die sich überschneiden, Pläne, die "
                                + "nie gelten, und fehlende Animationen.")
                    .text("ja", "Parison は、たどり着けない立ち寄り先、重なる移動、決して適用されない予定、足りないアニメーションを指摘します。")
                    .in(DAYS)
                .and()
                .feature(ChangeKind.NEW, "exports")
                    .title("Exports for code and for people")
                    .title("de", "Exporte für Code und für Menschen")
                    .title("ja", "コード向けと人向けの書き出し")
                    .text("Export characters as JSON for your game, or as a readable character sheet to share with "
                                + "the team.")
                    .text("de", "Exportiere Figuren als JSON für dein Spiel oder als lesbaren Steckbrief für das Team.")
                    .text("ja", "キャラクターをゲーム用の JSON として、またはチームと共有できる読みやすいキャラクターシートとして書き出せます。")
                    .in(SHARING)
                .and()
                .entry(ChangeKind.NEW, "team-fields")
                    .title("Fields of your own")
                    .title("de", "Eigene Felder")
                    .title("ja", "独自のフィールド")
                    .text("Define the fields your team needs once in the cast, and every character has them.")
                    .text("de", "Leg die Felder, die dein Team braucht, einmal in der Besetzung an, und jede Figur hat "
                                + "sie.")
                    .text("ja", "チームに必要なフィールドをキャストで一度定義すれば、すべてのキャラクターに備わります。")
                    .in(CAST)
                .and()
                .entry(ChangeKind.NEW, "expressions")
                    .title("Portraits per expression")
                    .title("de", "Porträts je Ausdruck")
                    .title("ja", "表情ごとの肖像")
                    .text("Give each character a portrait for every expression the cast uses.")
                    .text("de", "Gib jeder Figur ein Porträt für jeden Ausdruck, den die Besetzung nutzt.")
                    .text("ja", "キャストで使う表情ごとに、各キャラクターの肖像を用意できます。")
                    .in(LOOKS)
                .and()
                .entry(ChangeKind.NEW, "look-variants")
                    .title("Looks that change with the world")
                    .title("de", "Aussehen, das sich mit der Welt ändert")
                    .title("ja", "ワールドに合わせて変わる見た目")
                    .text("A character can wear another look under a condition, such as a coat in winter.")
                    .text("de", "Eine Figur kann unter einer Bedingung anders aussehen, etwa mit Mantel im Winter.")
                    .text("ja", "冬はコートを着るなど、条件に応じてキャラクターの見た目を変えられます。")
                    .in(LOOKS)
                .and()
                .entry(ChangeKind.NEW, "export-keys")
                    .title("Stable export keys")
                    .title("de", "Stabile Export-Schlüssel")
                    .title("ja", "変わらない書き出しキー")
                    .text("Each character has a key unique in the project. When you change it, the former keys are "
                            + "kept.")
                    .text("de", "Jede Figur hat einen im Projekt eindeutigen Schlüssel. Änderst du ihn, bleiben die "
                                + "früheren Schlüssel erhalten.")
                    .text("ja", "各キャラクターにはプロジェクト内で一意のキーがあり、変更しても以前のキーは保持されます。")
                    .in(SHARING)
                .and()
                .entry(ChangeKind.NEW, "agent-tools")
                    .title("Agent tools")
                    .title("de", "Agenten-Werkzeuge")
                    .title("ja", "エージェント用ツール")
                    .text("Agents connected to Parison can read characters and simulate their day, add characters, "
                            + "change their values, write their names and descriptions, and review them.")
                    .text("de", "Mit Parison verbundene Agenten können Figuren lesen und ihren Tag simulieren, Figuren "
                                + "anlegen, ihre Werte ändern, ihre Namen und Beschreibungen schreiben und sie prüfen.")
                    .text("ja", "Parison に接続したエージェントは、キャラクターを読み、一日をシミュレートし、追加し、値を変更し、"
                                + "名前と説明を書き、レビューできます。")
                    .in(SHARING)
                .and()
                .entry(ChangeKind.NEW, "birthday-check")
                    .title("Birthdays on your calendar")
                    .title("de", "Geburtstage in deinem Kalender")
                    .title("ja", "カレンダーに合う誕生日")
                    .text("Parison points out a birthday in a period your world's calendar does not have, or past "
                            + "the end of its period.")
                    .text("de", "Parison weist auf einen Geburtstag hin, dessen Abschnitt der Kalender deiner Welt "
                                + "nicht hat oder der hinter dem Ende seines Abschnitts liegt.")
                    .text("ja", "ワールドのカレンダーにない期間の誕生日や、期間の終わりを過ぎた誕生日を、"
                                + "Parison が知らせます。")
                    .in(CAST)
                .and()
                .entry(ChangeKind.NEW, "own-aspects")
                    .title("Values that stay with each character")
                    .title("de", "Werte, die bei jeder Figur bleiben")
                    .title("ja", "キャラクターごとに残る値")
                    .text("A module can mark values as not inherited: an archetype then never passes them on, and each "
                            + "character keeps its own.")
                    .text("de", "Ein Modul kann Werte als nicht vererbt kennzeichnen: Ein Archetyp gibt sie dann nie "
                                + "weiter, und jede Figur behält ihre eigenen.")
                    .text("ja", "モジュールは値を継承しないものとして指定できます。アーキタイプはそれを引き継がず、"
                                + "各キャラクターが自分の値を保ちます。")
                    .in(CAST);
    }
}
