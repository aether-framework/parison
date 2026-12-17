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
package de.splatgames.parison.story;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.release.ChangeKind;
import org.jetbrains.annotations.NotNull;

/**
 * The release notes of the Story module: what a project gains from a story that is asked into being, laid out in a
 * shape, told in moments and read back as a graph, a status and files, told as a story.
 *
 * <p>{@link StoryModule#define(ModuleSpec)} calls {@link #declare(ModuleSpec)}, so the history grows here and not in
 * the module's declaration. Each release has a method of its own, newest first; every text is written in English,
 * German and Japanese, which the module's test asserts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoryReleases {

    /**
     * The area of writing: the first questions, the shape, the moments, the threads and the characters' arcs.
     */
    @NotNull
    static final String WRITING = "writing";

    /**
     * The area of reading back: the graph, the status and the files.
     */
    @NotNull
    static final String OVERVIEW = "overview";

    /**
     * Not instantiated.
     */
    private StoryReleases() {
    }

    /**
     * Declares the areas and every release of the module, newest first.
     *
     * @param module the module's specification
     */
    static void declare(@NotNull final ModuleSpec module) {
        module.area(WRITING).name("Writing the story").name("de", "Die Geschichte schreiben")
                .name("ja", "ストーリーを書く");
        module.area(OVERVIEW).name("Seeing where it stands").name("de", "Sehen, wo sie steht")
                .name("ja", "今の状態を見る");
        declareFirst(module);
    }

    /**
     * Declares release 0.1.0: one story per project, begun with a few questions, laid out in a shape, told in moments
     * with their threads and characters, and read back as a graph, a status and three files.
     *
     * @param module the module's specification
     */
    private static void declareFirst(@NotNull final ModuleSpec module) {
        module.release("0.1.0")
                .on("2026-12-18")
                .headline("Find the story of your game, one question at a time")
                .headline("de", "Finde die Geschichte deines Spiels, eine Frage nach der anderen")
                .headline("ja", "ゲームの物語を、ひとつずつの質問から見つける")
                .lead("Parison asks, you answer, and your words become a story everyone on the team can read. It "
                            + "never writes a sentence for you.")
                .lead("de", "Parison fragt, du antwortest, und aus deinen Worten wird eine Geschichte, die alle im "
                            + "Team lesen können. Es schreibt nie einen Satz für dich.")
                .lead("ja", "Parison が質問し、あなたが答えると、その言葉がチーム全員の読めるストーリーになります。"
                            + "Parison があなたの代わりに文章を書くことはありません。")
                .highlight("questions")
                    .title("Six questions instead of a blank page")
                    .title("de", "Sechs Fragen statt einer leeren Seite")
                    .title("ja", "白紙の代わりに六つの質問")
                    .text("Who is it about, what stands in the way, how does it end? Each question shows an example "
                                + "beside it, and \"ask me later\" is always there.")
                    .text("de", "Um wen geht es, was steht im Weg, wie endet es? Neben jeder Frage steht ein "
                                + "Beispiel, und „Später fragen“ gibt es immer.")
                    .text("ja", "誰の話か、何が立ちはだかるか、どう終わるか。どの質問にも例が添えられ、"
                                + "「あとで答える」もいつでも選べます。")
                    .in(WRITING)
                .and()
                .feature(ChangeKind.NEW, "shape")
                    .title("A shape that holds it together")
                    .title("de", "Eine Form, die alles zusammenhält")
                    .title("ja", "全体を支える形")
                    .text("Pick one of four shapes, from a backbone to the seasons of a life sim. Each part asks what "
                                + "belongs in it.")
                    .text("de", "Wähle eine von vier Formen, vom Grundgerüst bis zu den Jahreszeiten einer "
                                + "Lebenssimulation. Jeder Abschnitt fragt, was hineingehört.")
                    .text("ja", "骨組みから生活シムの季節まで、四つの形から一つを選べます。各場面が、そこに何が入るかを"
                                + "尋ねます。")
                    .in(WRITING)
                .and()
                .feature(ChangeKind.NEW, "moments")
                    .title("Moments, threads and flags")
                    .title("de", "Momente, Stränge und Flags")
                    .title("ja", "出来事、筋、フラグ")
                    .text("Write what happens in a line, put it in order by keyboard or drag, and say who is there, "
                                + "which thread it moves and which flags it sets or needs.")
                    .text("de", "Schreib in einer Zeile, was passiert, bring es per Tastatur oder Ziehen in "
                                + "Reihenfolge und sag, wer dabei ist, welchen Strang es bewegt und welche Flags es "
                                + "setzt oder braucht.")
                    .text("ja", "起こることを一行で書き、キーボードやドラッグで並べ、誰がいるか、どの筋を進めるか、"
                                + "どのフラグを立てる・必要とするかを決められます。")
                    .in(WRITING)
                .and()
                .feature(ChangeKind.NEW, "cast")
                    .title("Arcs for your characters")
                    .title("de", "Bögen für deine Figuren")
                    .title("ja", "登場人物のアーク")
                    .text("Six questions per character: what they want, what they lack and how they change. The page "
                                + "also shows who is in no moment yet.")
                    .text("de", "Sechs Fragen pro Figur: was sie will, was ihr fehlt und wie sie sich verändert. Die "
                                + "Seite zeigt auch, wer noch in keinem Moment vorkommt.")
                    .text("ja", "一人につき六つの質問：望むもの、欠けているもの、どう変わるか。まだどの出来事にも"
                                + "出ていない人物もわかります。")
                    .in(WRITING)
                .and()
                .feature(ChangeKind.NEW, "graph")
                    .title("The story as a graph and as a list")
                    .title("de", "Die Geschichte als Graph und als Liste")
                    .title("ja", "グラフとリストで見るストーリー")
                    .text("See which moment leads to which, by thread or by character, and where a flag is needed "
                                + "that nothing sets. The same as a list for the keyboard and screen readers.")
                    .text("de", "Sieh, welcher Moment zu welchem führt, nach Strang oder nach Figur, und wo ein Flag "
                                + "gebraucht wird, das nichts setzt. Dasselbe als Liste für Tastatur und "
                                + "Bildschirmleser.")
                    .text("ja", "どの出来事がどれにつながるかを筋別・人物別に見られ、誰も立てないのに必要とされる"
                                + "フラグもわかります。キーボードとスクリーンリーダー向けに同じ内容をリストでも。")
                    .in(OVERVIEW)
                .and()
                .feature(ChangeKind.NEW, "status")
                    .title("Where the story stands")
                    .title("de", "Wo die Geschichte steht")
                    .title("ja", "ストーリーの今")
                    .text("How many moments are ideas, worked out or settled, the parts still open, what is left "
                                + "loose and which moments nobody has touched for a while. It reports and leaves the "
                                + "judging to you.")
                    .text("de", "Wie viele Momente Ideen, ausgearbeitet oder fest sind, welche Abschnitte noch offen "
                                + "sind, was lose ist und welche Momente länger niemand angefasst hat. Es berichtet "
                                + "und überlässt das Urteil dir.")
                    .text("ja", "思いつき・練ってある・決まりの出来事の数、まだ空いている場面、つながっていないもの、"
                                + "しばらく誰も触れていない出来事がわかります。報告するだけで、判断はあなたに任せます。")
                    .in(OVERVIEW)
                .and()
                .feature(ChangeKind.NEW, "files")
                    .title("A pitch, a story bible and a status as files")
                    .title("de", "Pitch, Story-Bibel und Stand als Dateien")
                    .title("ja", "企画の紹介、ストーリーバイブル、進み具合をファイルで")
                    .text("Download Markdown files in English, German or Japanese. What is not written yet appears as "
                                + "an open question, never as invented text.")
                    .text("de", "Lade Markdown-Dateien auf Englisch, Deutsch oder Japanisch herunter. Was noch nicht "
                                + "geschrieben ist, erscheint als offene Frage, nie als erfundener Text.")
                    .text("ja", "英語・ドイツ語・日本語の Markdown ファイルをダウンロードできます。まだ書かれていない"
                                + "ところは未回答の質問として載り、作り話で埋められることはありません。")
                    .in(OVERVIEW)
                .and()
                .entry(ChangeKind.NEW, "example")
                    .title("A small example to look at")
                    .title("de", "Ein kleines Beispiel zum Anschauen")
                    .title("ja", "見て参考にできる小さな例")
                    .text("A short finished story about a diver shows how the parts fit. Nothing is added to your "
                                + "project until you copy it.")
                    .text("de", "Eine kurze fertige Geschichte über eine Taucherin zeigt, wie die Teile "
                                + "zusammenpassen. In dein Projekt kommt nichts, bis du sie kopierst.")
                    .text("ja", "ダイバーの短い完成例で、各部分のつながりがわかります。コピーするまで、プロジェクトに"
                                + "は何も追加されません。")
                    .in(WRITING)
                .and()
                .entry(ChangeKind.NEW, "agent-tools")
                    .title("Agent tools")
                    .title("de", "Agenten-Werkzeuge")
                    .title("ja", "エージェント用ツール")
                    .text("Agents connected to Parison can read the story, add moments to it, put them in "
                                + "another order and write a character's arc, within what their mode allows.")
                    .text("de", "Mit Parison verbundene Agenten können die Geschichte lesen, Momente hinzufügen, "
                                + "sie umordnen und den Bogen einer Figur schreiben, so weit ihr Modus es erlaubt.")
                    .text("ja", "Parison に接続したエージェントは、ストーリーを読み、出来事を追加し、順番を入れ替え、"
                                + "キャラクターのアークを書けます。モードで許された範囲に限ります。")
                    .in(OVERVIEW);
    }
}
