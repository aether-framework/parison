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

package de.splatgames.parison.dialog;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.release.ChangeKind;
import org.jetbrains.annotations.NotNull;

/**
 * The release notes of the Dialogs module: what a team gains from conversations it writes, plays through and hands
 * to its game, told as a story.
 *
 * <p>{@link DialogModule#define(ModuleSpec)} calls {@link #declare(ModuleSpec)}, so the history grows here and not in
 * the module's declaration. Each release has a method of its own, newest first; every text is written in English,
 * German and Japanese, which the module's test asserts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DialogReleases {

    /**
     * The area of writing a conversation: its lines, answers, conditions and changes.
     */
    @NotNull
    static final String WRITING = "writing";

    /**
     * The area of trying a conversation out and finding what is wrong in it.
     */
    @NotNull
    static final String PLAYING = "playing";

    /**
     * The area of what leaves the project and what comes in to start from.
     */
    @NotNull
    static final String SHARING = "sharing";

    /**
     * Not instantiated.
     */
    private DialogReleases() {
    }

    /**
     * Declares the areas and every release of the module, newest first.
     *
     * @param module the module's specification
     */
    static void declare(@NotNull final ModuleSpec module) {
        module.area(WRITING).name("Writing").name("de", "Schreiben").name("ja", "執筆");
        module.area(PLAYING).name("Playing through").name("de", "Durchspielen").name("ja", "試しにプレイ");
        module.area(SHARING).name("Export and examples").name("de", "Export und Beispiele").name("ja", "書き出しと例");
        declareFirst(module);
    }

    /**
     * Declares release 0.1.0: conversations written as an outline, played through, told in every language, checked,
     * exported and started from examples.
     *
     * @param module the module's specification
     */
    private static void declareFirst(@NotNull final ModuleSpec module) {
        module.release("0.1.0")
                .on("2026-12-18")
                .headline("Conversations you write, play through and hand to your game")
                .headline("de", "Gespräche, die du schreibst, durchspielst und deinem Spiel gibst")
                .headline("ja", "書いて、試して、ゲームに渡せる会話")
                .lead("Write who says what, what the player can answer and what follows from it, then play it "
                            + "through before anybody builds it.")
                .lead("de", "Schreib, wer was sagt, was der Spieler antworten kann und was daraus folgt, und spiel es "
                            + "durch, bevor jemand es einbaut.")
                .lead("ja", "誰が何を言い、プレイヤーが何と答え、その結果どうなるかを書き、組み込む前に試せます。")
                .highlight("outline")
                    .title("A conversation as you read it")
                    .title("de", "Ein Gespräch, wie man es liest")
                    .title("ja", "読む順に並ぶ会話")
                    .text("Lines stand in the order they are spoken; answers and conditions open their own ways. "
                                + "Enter adds the next line.")
                    .text("de", "Die Sätze stehen in der Reihenfolge, in der sie gesprochen werden; Antworten und "
                                + "Bedingungen öffnen eigene Wege. Enter fügt den nächsten Satz an.")
                    .text("ja", "セリフは話される順に並び、選択肢と条件はそれぞれの分岐を開きます。Enter で次のセリフを追加できます。")
                    .in(WRITING)
                .and()
                .highlight("play")
                    .title("Play it through")
                    .title("de", "Spiel es durch")
                    .title("ja", "通しでプレイ")
                    .text("Talk your way through a conversation as the player would, with the world's conditions "
                                + "and changes, and see where it leads.")
                    .text("de", "Geh ein Gespräch so durch, wie der Spieler es erlebt, mit den Bedingungen und "
                                + "Änderungen der Welt, und sieh, wohin es führt.")
                    .text("ja", "プレイヤーと同じように、ワールドの条件と変化を含めて会話を進め、どこへ続くかを確かめられます。")
                    .in(PLAYING)
                .and()
                .highlight("words")
                    .title("Every line in every language")
                    .title("de", "Jeder Satz in jeder Sprache")
                    .title("ja", "すべてのセリフをすべての言語で")
                    .text("The words live in Translation, so translators see each line with its speaker and what "
                                + "came before.")
                    .text("de", "Die Worte liegen in der Übersetzung, so sehen Übersetzer jeden Satz mit seinem "
                                + "Sprecher und dem, was davor kam.")
                    .text("ja", "セリフは翻訳モジュールにあり、翻訳者は各セリフを話者と前の流れとともに見られます。")
                    .in(WRITING)
                .and()
                .feature(ChangeKind.NEW, "choices")
                    .title("Answers, conditions and changes")
                    .title("de", "Antworten, Bedingungen und Änderungen")
                    .title("ja", "選択肢、条件、変化")
                    .text("Offer answers once or under a condition, branch on the world's state, change it, jump "
                                + "back to a choice or start a cutscene.")
                    .text("de", "Biete Antworten einmal oder unter einer Bedingung an, verzweige nach dem Zustand der "
                                + "Welt, ändere ihn, spring zu einer Wahl zurück oder starte eine Zwischensequenz.")
                    .text("ja", "一度だけ、または条件付きの選択肢、ワールドの状態による分岐と変更、選択肢への戻り、カットシーンの開始ができます。")
                    .in(WRITING)
                .and()
                .feature(ChangeKind.NEW, "check")
                    .title("What no player reaches")
                    .title("de", "Was kein Spieler erreicht")
                    .title("ja", "どのプレイヤーも届かない所")
                    .text("Parison points out parts no player gets to, jumps that lead nowhere and lines nobody "
                                + "has written yet.")
                    .text("de", "Parison zeigt Teile, zu denen kein Spieler kommt, Sprünge ins Leere und Sätze, die "
                                + "noch niemand geschrieben hat.")
                    .text("ja", "どのプレイヤーも届かない部分、行き先のないジャンプ、まだ誰も書いていないセリフを Parison が知らせます。")
                    .in(PLAYING)
                .and()
                .feature(ChangeKind.NEW, "export")
                    .title("Open JSON and a screenplay")
                    .title("de", "Offenes JSON und ein Drehbuch")
                    .title("ja", "オープンな JSON と台本")
                    .text("Export a conversation with its words in every language as open JSON for your engine, "
                                + "or as a screenplay to read and record.")
                    .text("de", "Exportiere ein Gespräch mit seinen Worten in jeder Sprache als offenes JSON für deine "
                                + "Engine oder als Drehbuch zum Lesen und Aufnehmen.")
                    .text("ja", "会話をすべての言語のセリフごと、エンジン向けのオープンな JSON か、読んで収録するための台本として書き出せます。")
                    .in(SHARING)
                .and()
                .feature(ChangeKind.NEW, "examples")
                    .title("Start from an example")
                    .title("de", "Mit einem Beispiel anfangen")
                    .title("ja", "例から始める")
                    .text("Copy a greeting, a quest or an inn with topics into an empty conversation, with its cast "
                                + "and its words, and make it yours.")
                    .text("de", "Kopiere eine Begrüßung, einen Auftrag oder ein Gasthaus mit Themen samt Besetzung und "
                                + "Worten in ein leeres Gespräch und mach es zu deinem.")
                    .text("ja", "あいさつ、頼みごと、話題のある宿屋を、登場人物とセリフごと空の会話にコピーして自分のものにできます。")
                    .in(SHARING)
                .and()
                .entry(ChangeKind.NEW, "agent-tools")
                    .title("Agent tools")
                    .title("de", "Agenten-Werkzeuge")
                    .title("ja", "エージェント用ツール")
                    .text("Agents connected to Parison can read a conversation and add, move or remove its lines, "
                                + "choices and conditions. They never change one that changed since they read it.")
                    .text("de", "Verbundene Agenten können ein Gespräch lesen und seine Zeilen, Auswahlen und "
                                + "Bedingungen hinzufügen, verschieben oder entfernen. Ein seit dem Lesen geändertes "
                                + "fassen sie nicht an.")
                    .text("ja", "Parison に接続したエージェントは、会話を読み、セリフ・選択肢・条件を追加・移動・削除"
                                + "できます。読んだあとに変更された会話には手を出しません。")
                    .in(WRITING);
    }
}
