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

package de.splatgames.parison.translation;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.release.ChangeKind;
import org.jetbrains.annotations.NotNull;

/**
 * The release notes of the Translation module: what translators, reviewers and source writers gained, told to each of
 * them by the activities they chose.
 *
 * <p>{@link TranslationModule#define(ModuleSpec)} calls {@link #declare(ModuleSpec)}, so the history grows here and
 * not in the module's declaration. Each release has a method of its own, newest first. The notes use the public
 * release declaration only, as any module does; every text is written in English, German and Japanese, which the
 * module's test asserts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationReleases {

    /**
     * Prevents instantiation; the class only declares.
     */
    private TranslationReleases() {
    }

    /**
     * Declares every release of the module, newest first.
     *
     * @param module the specification to declare into
     */
    static void declare(@NotNull final ModuleSpec module) {
        module.area("translating").name("Translating and reviewing").name("de", "Übersetzen und Prüfen")
                .name("ja", "翻訳とレビュー");
        module.area("source").name("Writing the source").name("de", "Ausgangstexte schreiben")
                .name("ja", "原文の作成");
        module.screenshot("work-view")
                .alt("The Work view with the queues of German that is left to translate and to review")
                .alt("de", "Die Ansicht Arbeit mit den Listen dessen, was auf Deutsch zu übersetzen und zu prüfen ist")
                .alt("ja", "ドイツ語で未翻訳・要レビューの作業をキューに並べた「作業」ビュー")
                .dark().languages("de", "ja");
        module.screenshot("source-queues")
                .alt("The queues of writing the source: source to write, notes to write and problems")
                .alt("de", "Die Listen der Ausgangstexte: Ausgangstext zu schreiben, Notizen zu schreiben und Probleme")
                .alt("ja", "原文の作成のキュー：原文が未作成、メモが未作成、問題")
                .dark().languages("de", "ja");
        declareFirst(module);
    }

    /**
     * Declares release 0.1.0, the module's first: translation tables with their keys, notes and languages, the queues
     * of translators, reviewers and source writers, texts that other modules own, the files a game reads, and the
     * tools of connected agents.
     *
     * @param module the specification to declare into
     */
    private static void declareFirst(@NotNull final ModuleSpec module) {
        module.release("0.1.0")
                .on("2026-12-18")
                .headline("The texts of your game in every language")
                .headline("de", "Die Texte deines Spiels in jeder Sprache")
                .headline("ja", "ゲームのテキストを、すべての言語で")
                .lead("Keep every string with its key and note, translate and review it language by language, and "
                        + "see what is left for whom.")
                .lead("de", "Halte jeden Text mit Schlüssel und Notiz fest, übersetze und prüfe ihn Sprache für "
                        + "Sprache und sieh, was für wen offen ist.")
                .lead("ja", "すべてのテキストをキーとメモとともに管理し、言語ごとに翻訳・レビューして、誰に何が残って"
                        + "いるかを把握できます。")
                .highlight("tables")
                    .title("Translation tables")
                    .title("de", "Übersetzungstabellen")
                    .title("ja", "翻訳テーブル")
                    .text("Each string has a key you can rename without breaking what refers to it, a note on what "
                            + "it means and its text in every language. Progress shows what each language has done.")
                    .text("de", "Jeder Text hat einen Schlüssel, den du umbenennen kannst, ohne Verweise zu brechen, "
                            + "eine Notiz zu seiner Bedeutung und seinen Text in jeder Sprache. Der Fortschritt zeigt "
                            + "jede Sprache.")
                    .text("ja", "各テキストには、参照を壊さずに名前を変えられるキー、意味を伝えるメモ、各言語の訳があり"
                            + "ます。進捗で言語ごとの完了状況がわかります。")
                    .illustration(TranslationWork.TRANSLATE)
                    .demo(TranslationWork.TRANSLATE)
                    .in("translating")
                    .forActivities(TranslationWork.TRANSLATE, TranslationWork.WRITE_SOURCE)
                    .opens(TranslationModule.TABLE)
                .and()
                .highlight("work-queues")
                    .title("The Work view")
                    .title("de", "Die Ansicht Arbeit")
                    .title("ja", "「作業」ビュー")
                    .text("The Work view lists what is left in your language by queue: to translate, outdated, needs "
                            + "review and problems. Work through one string at a time.")
                    .text("de", "Die Ansicht Arbeit listet, was in deiner Sprache offen ist, nach Listen: Zu "
                            + "übersetzen, Veraltet, Zu prüfen und Probleme. Du arbeitest Text für Text.")
                    .text("ja", "「作業」ビューでは、あなたの言語で残っている作業が「未翻訳」「要更新」「要レビュー」"
                            + "「問題あり」のキューに並びます。1件ずつ進められます。")
                    .screenshot("work-view")
                    .in("translating")
                    .forActivities(TranslationWork.TRANSLATE, TranslationWork.REVIEW)
                    .opens(TranslationModule.TABLE)
                .and()
                .highlight("review")
                    .title("Review, alone or a whole queue at once")
                    .title("de", "Prüfen, einzeln oder eine ganze Liste auf einmal")
                    .title("ja", "1件ずつ、またはキューごとにレビュー")
                    .text("Approve a translation or send it back. Select every string of a queue to confirm the "
                            + "drafts, approve the texts or keep the translations together.")
                    .text("de", "Gib eine Übersetzung frei oder gib sie zurück. Wähle alle Texte einer Liste aus, um "
                            + "die Entwürfe zu bestätigen, die Texte freizugeben oder die Übersetzungen zu behalten.")
                    .text("ja", "翻訳を承認するか、差し戻します。キューのテキストをまとめて選択し、下書きの確定、"
                            + "テキストの承認、翻訳の維持を一度に行えます。")
                    .illustration(TranslationWork.REVIEW)
                    .demo(TranslationWork.REVIEW)
                    .in("translating")
                    .forActivities(TranslationWork.REVIEW)
                    .opens(TranslationModule.TABLE)
                .and()
                .feature(ChangeKind.NEW, "write-source")
                    .title("Queues for writing the source")
                    .title("de", "Listen für die Ausgangstexte")
                    .title("ja", "原文の作成のためのキュー")
                    .text("Writing the source has queues of its own in the source language: source to write, notes to "
                            + "write, made translations outdated and problems in the source.")
                    .text("de", "Das Schreiben der Ausgangstexte hat eigene Listen in der Ausgangssprache: "
                            + "Ausgangstext zu schreiben, Notizen zu schreiben, Übersetzungen veraltet und Probleme im "
                            + "Ausgangstext.")
                    .text("ja", "原文の作成には、原文の言語で専用のキューがあります。「原文が未作成」「メモが未作成」"
                            + "「翻訳が要更新に」「原文の問題」です。")
                    .screenshot("source-queues")
                    .in("source")
                    .forActivities(TranslationWork.WRITE_SOURCE)
                    .opens(TranslationModule.TABLE)
                .and()
                .feature(ChangeKind.NEW, "owned-texts")
                    .title("Texts that other modules write")
                    .title("de", "Texte, die andere Module schreiben")
                    .title("ja", "他のモジュールが書くテキスト")
                    .text("A character's name or a line of a dialog lands in your tables by itself and shows its owner "
                            + "with a lock. Translate it like any row; the key stays with its owner.")
                    .text("de", "Der Name einer Figur oder eine Zeile eines Dialogs landet von selbst in deinen "
                            + "Tabellen und zeigt seinen Besitzer mit einem Schloss. Du übersetzt sie wie jede Zeile.")
                    .text("ja", "キャラクターの名前や会話の行は自動で表に入り、鍵のアイコンで持ち主を示します。他の行と"
                            + "同じように翻訳でき、キーは持ち主が管理します。")
                    .in("translating")
                    .forActivities(TranslationWork.TRANSLATE, TranslationWork.REVIEW)
                .and()
                .feature(ChangeKind.NEW, "speakers")
                    .title("Characters as speakers")
                    .title("de", "Figuren als Sprecher")
                    .title("ja", "話し手としてのキャラクター")
                    .text("Pick the character who speaks a line. Their face, name and role appear beside the line, "
                                + "and the name follows when the character is renamed.")
                    .text("de", "Wähle die Figur, die eine Zeile spricht. Gesicht, Name und Rolle stehen neben der "
                                + "Zeile, und der Name folgt, wenn die Figur umbenannt wird.")
                    .text("ja", "行を話すキャラクターを選べます。顔、名前、役割が行の横に表示され、キャラクターの名前を"
                            + "変えると表示も追従します。")
                    .in("translating")
                    .forActivities(TranslationWork.TRANSLATE, TranslationWork.REVIEW, TranslationWork.WRITE_SOURCE)
                .and()
                .feature(ChangeKind.NEW, "files")
                    .title("CSV and YAML")
                    .title("de", "CSV und YAML")
                    .title("ja", "CSV と YAML")
                    .text("Export a table as one CSV file for spreadsheets, with notes, speakers and maximum lengths, "
                            + "or as one YAML file per language for your game, and read both back.")
                    .text("de", "Exportiere eine Tabelle als CSV-Datei für Tabellenkalkulationen, mit Notizen, "
                            + "Sprechern und Höchstlängen, oder als YAML-Datei pro Sprache für dein Spiel, und lies "
                            + "beide wieder ein.")
                    .text("ja", "表は、メモ・話し手・最大文字数付きの表計算用 CSV ファイル1つとして、またはゲーム用に言語"
                            + "ごとの YAML ファイルとして書き出せ、どちらも読み戻せます。")
                    .in("source")
                .and()
                .entry(ChangeKind.NEW, "bulk-keys")
                    .title("Keys for many strings")
                    .title("de", "Tasten für viele Texte")
                    .title("ja", "複数テキスト用のキー")
                    .text("With strings selected, Alt+Shift+Enter confirms the drafts, Alt+Shift+A approves the texts "
                            + "and Alt+Shift+K keeps the translations.")
                    .text("de", "Sind Texte ausgewählt, bestätigt Alt+Umschalt+Enter die Entwürfe, Alt+Umschalt+A "
                            + "gibt die Texte frei und Alt+Umschalt+K behält die Übersetzungen.")
                    .text("ja", "テキストを選択した状態で、Alt+Shift+Enter で下書きを確定、Alt+Shift+A でテキストを承認、"
                            + "Alt+Shift+K で翻訳を維持します。")
                    .in("translating")
                    .forActivities(TranslationWork.TRANSLATE, TranslationWork.REVIEW)
                .and()
                .entry(ChangeKind.NEW, "only-my-changes")
                    .title("Only my changes")
                    .title("de", "Nur meine Änderungen")
                    .title("ja", "自分の変更のみ")
                    .text("Only my changes narrows a list to the strings you changed yourself, so you can go over your "
                            + "own work once more.")
                    .text("de", "Nur meine Änderungen zeigt in einer Liste nur die Texte, die du selbst geändert "
                            + "hast, damit du deine Arbeit noch einmal durchgehen kannst.")
                    .text("ja", "「自分の変更のみ」で、自分が変更したテキストだけに絞り込めます。自分の作業を見直すときに"
                            + "便利です。")
                    .in("translating")
                .and()
                .entry(ChangeKind.NEW, "history-filter")
                    .title("A string's history, filtered")
                    .title("de", "Der Verlauf eines Textes, gefiltert")
                    .title("ja", "絞り込めるテキストの履歴")
                    .text("A string's history shows this language, all languages, the source or everything. "
                            + "Alt+Shift+H opens it.")
                    .text("de", "Der Verlauf eines Textes zeigt diese Sprache, alle Sprachen, den Quelltext oder "
                            + "alles. Alt+Umschalt+H öffnet ihn.")
                    .text("ja", "テキストの履歴は、この言語、すべての言語、原文、すべての変更に切り替えて表示できます。"
                            + "Alt+Shift+H で開きます。")
                    .in("translating")
                .and()
                .entry(ChangeKind.NEW, "outdated-by-change")
                    .title("Keep, restore or hand on")
                    .title("de", "Behalten, zurücksetzen oder weitergeben")
                    .title("ja", "維持・復元・引き継ぎ")
                    .text("When your change to a source text outdates translations, keep them for a typo, restore "
                            + "the earlier text, or leave them for the translators.")
                    .text("de", "Macht deine Änderung an einem Ausgangstext Übersetzungen veraltet, behältst du sie "
                            + "bei einem Tippfehler, stellst den vorherigen Text wieder her oder lässt sie für die "
                            + "Übersetzer.")
                    .text("ja", "原文の変更で翻訳が要更新になったら、誤字の修正なら翻訳を維持し、元の原文に戻すか、"
                            + "翻訳者に任せるかを選べます。")
                    .in("source")
                    .forActivities(TranslationWork.WRITE_SOURCE)
                .and()
                .entry(ChangeKind.NEW, "owned-source")
                    .title("Owners change the source")
                    .title("de", "Besitzer ändern den Ausgangstext")
                    .title("ja", "持ち主による原文の変更")
                    .text("When a character's name changes, its translations are marked outdated, as with any change "
                            + "of the source.")
                    .text("de", "Ändert sich der Name einer Figur, werden ihre Übersetzungen als veraltet markiert, "
                                + "wie bei jeder Änderung des Ausgangstexts.")
                    .text("ja", "キャラクターの名前が変わると、原文の変更と同じように、その翻訳は古いものとしてマーク"
                            + "されます。")
                    .in("translating")
                    .forActivities(TranslationWork.TRANSLATE, TranslationWork.REVIEW)
                .and()
                .entry(ChangeKind.NEW, "owner-visibility")
                    .title("Rows follow their owner's access")
                    .title("de", "Zeilen folgen dem Zugriff ihres Besitzers")
                    .title("ja", "行は持ち主のアクセス権に従う")
                    .text("A row that belongs to a character you cannot see stays hidden, in the table, its history, "
                            + "the progress and the search.")
                    .text("de", "Eine Zeile, die zu einer Figur gehört, die du nicht sehen kannst, bleibt verborgen: "
                                + "in der Tabelle, im Verlauf, im Fortschritt und in der Suche.")
                    .text("ja", "見る権限のないキャラクターに属する行は、表、履歴、進捗、検索のどこにも表示されません。")
                    .in("translating")
                    .forActivities(TranslationWork.TRANSLATE, TranslationWork.REVIEW)
                .and()
                .entry(ChangeKind.NEW, "refused-edits")
                    .title("Refused edits say why")
                    .title("de", "Abgelehnte Änderungen sagen, warum")
                    .title("ja", "拒否された編集は理由を示す")
                    .text("When a row cannot be changed or removed, you are told why, and nothing is stored halfway.")
                    .text("de", "Lässt sich eine Zeile nicht ändern oder entfernen, erfährst du, warum, und nichts "
                                + "wird halb gespeichert.")
                    .text("ja", "行を変更または削除できない場合は理由が表示され、中途半端な状態で保存されることは"
                            + "ありません。")
                    .in("translating")
                .and()
                .entry(ChangeKind.NEW, "activity-scenes")
                    .title("A scene of each kind of work")
                    .title("de", "Eine Szene für jede Arbeit")
                    .title("ja", "作業ごとの短いシーン")
                    .text("When a project asks what you do, translating, reviewing and writing the source each show "
                            + "a short scene of the work.")
                    .text("de", "Fragt ein Projekt, was du machst, zeigen Übersetzen, Prüfen und das Schreiben der "
                            + "Ausgangstexte jeweils eine kurze Szene der Arbeit.")
                    .text("ja", "プロジェクトで担当を尋ねられたとき、翻訳・レビュー・原文の作成のそれぞれに、作業の様子を"
                            + "示す短いシーンが表示されます。")
                    .in("translating")
                .and()
                .entry(ChangeKind.NEW, "agent-tools")
                    .title("Agent tools")
                    .title("de", "Agenten-Werkzeuge")
                    .title("ja", "エージェント用ツール")
                    .text("Agents can find and add strings, fill in, change and review translations, and read a "
                            + "table as CSV. They only touch the languages they are allowed to.")
                    .text("de", "Agenten können Texte finden und anlegen, Übersetzungen eintragen, ändern und prüfen "
                            + "und eine Tabelle als CSV lesen. Sie fassen nur erlaubte Sprachen an.")
                    .text("ja", "エージェントはテキストを検索・追加し、翻訳の入力・変更・レビューを行い、表を CSV として"
                            + "読めます。作業が許可された言語にしか触れません。")
                    .in("translating")
                .and()
                .entry(ChangeKind.NEW, "agent-prompts")
                    .title("Prompts for agents")
                    .title("de", "Vorlagen für Agenten")
                    .title("ja", "エージェント用プロンプト")
                    .text("Ready-made prompts ask an agent to review the untranslated strings or to proofread a "
                            + "language.")
                    .text("de", "Fertige Vorlagen bitten einen Agenten, die unübersetzten Texte zu prüfen oder eine "
                                + "Sprache Korrektur zu lesen.")
                    .text("ja", "用意されたプロンプトで、エージェントに未翻訳のテキストの確認や言語の校正を頼めます。")
                    .in("translating");
    }
}
