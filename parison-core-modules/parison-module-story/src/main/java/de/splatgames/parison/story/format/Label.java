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

package de.splatgames.parison.story.format;

import org.jetbrains.annotations.NotNull;

/**
 * The fixed words of the exported files, in every language a file can be written in.
 *
 * <p>An exported file holds these words, the questions of the catalog and what people typed, and nothing else.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum Label {

    /**
     * {@code Pitch}
     */
    PITCH("Pitch", "Pitch", "企画の紹介"),

    /**
     * {@code Story bible}
     */
    BIBLE("Story bible", "Story-Bibel", "ストーリーバイブル"),

    /**
     * {@code Status overview}
     */
    STATUS("Status overview", "Stand der Geschichte", "物語の進み具合"),

    /**
     * {@code This file holds what the person who exported it may see.}
     */
    SEEN("This file holds what the person who exported it may see.",
            "Diese Datei enthält, was die Person sehen darf, die sie exportiert hat.",
            "このファイルには、書き出した人が見られる内容だけが入っています。"),

    /**
     * {@code This file is not complete}
     */
    INCOMPLETE("This file is not complete", "Diese Datei ist nicht vollständig", "このファイルは完全ではありません"),

    /**
     * {@code The story itself could not be read: what it is about, its parts and its threads are missing here.}
     */
    STORY_UNREAD("The story itself could not be read: what it is about, its parts and its threads are missing here.",
            "Die Geschichte selbst ließ sich nicht lesen: Worum es geht, ihre Abschnitte und ihre Stränge fehlen hier.",
            "物語そのものを読み込めませんでした。内容、場面、筋はここに含まれていません。"),

    /**
     * {@code There is no story here, or it is not visible to the person who exported this file.}
     */
    STORY_MISSING("There is no story here, or it is not visible to the person who exported this file.",
            "Hier gibt es keine Geschichte, oder sie ist für die Person, die exportiert hat, nicht sichtbar.",
            "ここには物語がないか、書き出した人には表示できません。"),

    /**
     * {@code Moments that could not be read}
     */
    POINTS_UNREAD("Moments that could not be read", "Momente, die sich nicht lesen ließen", "読み込めなかった出来事"),

    /**
     * {@code Character arcs that could not be read}
     */
    ARCS_UNREAD("Character arcs that could not be read",
            "Figurenbögen, die sich nicht lesen ließen",
            "読み込めなかったキャラクターアーク"),

    /**
     * {@code Characters that are gone, or not visible to the person who exported this file}
     */
    PEOPLE_GONE("Characters that are gone, or not visible to the person who exported this file",
            "Figuren, die es nicht mehr gibt oder die für die Person, die exportiert hat, nicht sichtbar sind",
            "すでにないか、書き出した人には表示できない人物"),

    /**
     * {@code Characters without a name here, because the characters of the project are not available}
     */
    PEOPLE_UNAVAILABLE("Characters without a name here, because the characters of the project are not available",
            "Figuren ohne Namen, weil die Figuren des Projekts nicht verfügbar sind",
            "プロジェクトの人物を参照できないため、名前を表示できない人物"),

    /**
     * {@code Flags that are gone, or not visible to the person who exported this file}
     */
    FLAGS_GONE("Flags that are gone, or not visible to the person who exported this file",
            "Flags, die es nicht mehr gibt oder die für die Person, die exportiert hat, nicht sichtbar sind",
            "すでにないか、書き出した人には表示できないフラグ"),

    /**
     * {@code Flags without a name here, because the flags of the project are not available}
     */
    FLAGS_UNAVAILABLE("Flags without a name here, because the flags of the project are not available",
            "Flags ohne Namen, weil die Flags des Projekts nicht verfügbar sind",
            "プロジェクトのフラグを参照できないため、名前を表示できないフラグ"),

    /**
     * {@code Something was written with a newer version and is missing here.}
     */
    NEWER("Something was written with a newer version and is missing here.",
            "Etwas wurde mit einer neueren Version geschrieben und fehlt hier.",
            "新しいバージョンで書かれたため、ここに含まれていない内容があります。"),

    /**
     * {@code Entries left out because the file would be too long}
     */
    LEFT_OUT("Entries left out because the file would be too long",
            "Einträge, die fehlen, weil die Datei zu lang würde",
            "ファイルが長くなりすぎるため省いた項目"),

    /**
     * {@code This part could not be read.}
     */
    UNREAD_HERE("This part could not be read.", "Dieser Teil ließ sich nicht lesen.", "この部分は読み込めませんでした。"),

    /**
     * {@code The idea}
     */
    IDEA("The idea", "Die Idee", "アイデア"),

    /**
     * {@code In one sentence}
     */
    LOGLINE("In one sentence", "In einem Satz", "一文で言うと"),

    /**
     * {@code Where it takes place}
     */
    SETTING("Where it takes place", "Wo es spielt", "舞台"),

    /**
     * {@code Who it is about}
     */
    LEAD("Who it is about", "Um wen es geht", "誰の物語か"),

    /**
     * {@code What stands in the way}
     */
    OPPOSITION("What stands in the way", "Was im Weg steht", "立ちはだかるもの"),

    /**
     * {@code What is different at the end}
     */
    CHANGE("What is different at the end", "Was am Ende anders ist", "最後に変わっていること"),

    /**
     * {@code How it ends}
     */
    ENDING("How it ends", "Wie es ausgeht", "結末"),

    /**
     * {@code An answer from another version}
     */
    OTHER_ANSWER("An answer from another version", "Eine Antwort aus einer anderen Version", "別のバージョンの回答"),

    /**
     * {@code Not yet written}
     */
    NOT_WRITTEN("Not yet written", "Noch nicht geschrieben", "まだ書かれていません"),

    /**
     * {@code Set aside for later}
     */
    LATER("Set aside for later", "Für später zurückgestellt", "あとで考えることにした問い"),

    /**
     * {@code The story in parts}
     */
    PARTS("The story in parts", "Die Geschichte in Abschnitten", "場面ごとの物語"),

    /**
     * {@code Shape of the story}
     */
    SHAPE("Shape of the story", "Form der Geschichte", "物語の形"),

    /**
     * {@code A shape from another version}
     */
    SHAPE_UNKNOWN("A shape from another version", "Eine Form aus einer anderen Version", "別のバージョンの形"),

    /**
     * {@code No shape has been chosen yet.}
     */
    SHAPE_NONE("No shape has been chosen yet.", "Es ist noch keine Form gewählt.", "物語の形はまだ選ばれていません。"),

    /**
     * {@code Part from another version}
     */
    PART_UNKNOWN("Part from another version", "Abschnitt aus einer anderen Version", "別のバージョンの場面"),

    /**
     * {@code Threads}
     */
    THREADS("Threads", "Stränge", "筋"),

    /**
     * {@code There are no threads yet.}
     */
    THREADS_NONE("There are no threads yet.", "Es gibt noch keine Stränge.", "筋はまだありません。"),

    /**
     * {@code Unnamed thread}
     */
    THREAD_UNNAMED("Unnamed thread", "Strang ohne Namen", "名前のない筋"),

    /**
     * {@code Its question}
     */
    THREAD_QUESTION("Its question", "Die Frage dahinter", "この筋の問い"),

    /**
     * {@code Cast}
     */
    CAST("Cast", "Figuren", "登場人物"),

    /**
     * {@code No character has an arc yet.}
     */
    CAST_NONE("No character has an arc yet.", "Noch keine Figur hat einen Figurenbogen.", "キャラクターアークはまだありません。"),

    /**
     * {@code Role in the story}
     */
    ROLE("Role in the story", "Rolle in der Geschichte", "物語での役割"),

    /**
     * {@code Main character}
     */
    ROLE_LEAD("Main character", "Hauptfigur", "主人公"),

    /**
     * {@code Opposition}
     */
    ROLE_OPPOSITION("Opposition", "Gegenseite", "対立する側"),

    /**
     * {@code Ally}
     */
    ROLE_ALLY("Ally", "Auf derselben Seite", "味方"),

    /**
     * {@code Another role}
     */
    ROLE_OTHER("Another role", "Eine andere Rolle", "そのほかの役割"),

    /**
     * {@code What they want}
     */
    WANT("What they want", "Was die Figur will", "望んでいること"),

    /**
     * {@code What they lack}
     */
    LACK("What they lack", "Was der Figur fehlt", "欠けているもの"),

    /**
     * {@code What gets in their own way}
     */
    FLAW("What gets in their own way", "Womit sie sich selbst im Weg steht", "自分の足を引っぱるもの"),

    /**
     * {@code Who matters to them}
     */
    MATTERS("Who matters to them", "Wer der Figur wichtig ist", "大切な相手"),

    /**
     * {@code How they speak}
     */
    VOICE("How they speak", "Wie die Figur spricht", "話し方"),

    /**
     * {@code What changes in them}
     */
    TURN("What changes in them", "Was sich an der Figur ändert", "変わること"),

    /**
     * {@code Arc without a character}
     */
    PERSON_NONE("Arc without a character", "Figurenbogen ohne Figur", "人物のいないキャラクターアーク"),

    /**
     * {@code a character that is gone or not visible}
     */
    PERSON_GONE("a character that is gone or not visible",
            "eine Figur, die es nicht mehr gibt oder die nicht sichtbar ist",
            "すでにないか表示できない人物"),

    /**
     * {@code a character whose name is not available}
     */
    PERSON_UNAVAILABLE("a character whose name is not available",
            "eine Figur, deren Name nicht verfügbar ist",
            "名前を参照できない人物"),

    /**
     * {@code a character without a name}
     */
    PERSON_UNNAMED("a character without a name", "eine Figur ohne Namen", "名前のない人物"),

    /**
     * {@code What happens}
     */
    MOMENTS("What happens", "Was passiert", "起こること"),

    /**
     * {@code There are no moments yet.}
     */
    MOMENTS_NONE("There are no moments yet.", "Es gibt noch keine Momente.", "出来事はまだありません。"),

    /**
     * {@code Moment without a title}
     */
    UNTITLED("Moment without a title", "Moment ohne Titel", "タイトルのない出来事"),

    /**
     * {@code Title}
     */
    TITLE("Title", "Titel", "タイトル"),

    /**
     * {@code Part of the story}
     */
    PART("Part of the story", "Abschnitt der Geschichte", "物語の場面"),

    /**
     * {@code a part that is no longer there}
     */
    PART_GONE("a part that is no longer there", "ein Abschnitt, den es nicht mehr gibt", "なくなった場面"),

    /**
     * {@code a thread that is no longer there}
     */
    THREAD_GONE("a thread that is no longer there", "ein Strang, den es nicht mehr gibt", "なくなった筋"),

    /**
     * {@code Who is there}
     */
    PEOPLE("Who is there", "Wer dabei ist", "登場する人物"),

    /**
     * {@code Flags it sets}
     */
    SETS("Flags it sets", "Flags, die er setzt", "立てるフラグ"),

    /**
     * {@code Flags it needs}
     */
    NEEDS("Flags it needs", "Flags, die er braucht", "必要なフラグ"),

    /**
     * {@code a flag that is gone or not visible}
     */
    FLAG_GONE("a flag that is gone or not visible",
            "ein Flag, das es nicht mehr gibt oder das nicht sichtbar ist",
            "すでにないか表示できないフラグ"),

    /**
     * {@code a flag whose name is not available}
     */
    FLAG_UNAVAILABLE("a flag whose name is not available",
            "ein Flag, dessen Name nicht verfügbar ist",
            "名前を参照できないフラグ"),

    /**
     * {@code Note}
     */
    NOTE("Note", "Notiz", "メモ"),

    /**
     * {@code How settled it is}
     */
    STATE("How settled it is", "Wie fest es steht", "決まり具合"),

    /**
     * {@code Just an idea}
     */
    STATE_IDEA("Just an idea", "Nur eine Idee", "まだ思いつき"),

    /**
     * {@code Worked out}
     */
    STATE_DRAFTED("Worked out", "Ausgearbeitet", "練ってある"),

    /**
     * {@code Settled}
     */
    STATE_AGREED("Settled", "Steht fest", "決まり"),

    /**
     * {@code From another version}
     */
    OTHER_VERSION("From another version", "Aus einer anderen Version", "別のバージョンのもの"),

    /**
     * {@code In numbers}
     */
    COUNTS("In numbers", "In Zahlen", "数で見る"),

    /**
     * {@code What}
     */
    COUNTED("What", "Was", "項目"),

    /**
     * {@code Count}
     */
    COUNT("Count", "Anzahl", "数"),

    /**
     * {@code Moments}
     */
    COUNT_MOMENTS("Moments", "Momente", "出来事"),

    /**
     * {@code Moments with a place in the game}
     */
    COUNT_IN_GAME("Moments with a place in the game", "Momente mit einem Ort im Spiel", "ゲーム内に場所がある出来事"),

    /**
     * {@code Parts of the story}
     */
    COUNT_PARTS("Parts of the story", "Abschnitte der Geschichte", "物語の場面"),

    /**
     * {@code Characters}
     */
    COUNT_PEOPLE("Characters", "Figuren", "人物"),

    /**
     * {@code Character arcs}
     */
    COUNT_ARCS("Character arcs", "Figurenbögen", "キャラクターアーク"),

    /**
     * {@code Where it stands}
     */
    PROGRESS("Where it stands", "Stand", "状態"),

    /**
     * {@code Written}
     */
    WRITTEN("Written", "Geschrieben", "書いてある"),

    /**
     * {@code Not yet written}
     */
    OPEN("Not yet written", "Noch nicht geschrieben", "まだ書かれていない"),

    /**
     * {@code Worth a look}
     */
    FINDINGS("Worth a look", "Einen Blick wert", "見ておきたいところ"),

    /**
     * {@code Nothing stands out.}
     */
    FINDINGS_NONE("Nothing stands out.", "Nichts fällt auf.", "気になるところはありません。"),

    /**
     * {@code Not checked, because not everything could be read.}
     */
    NOT_CHECKED("Not checked, because not everything could be read.",
            "Nicht geprüft, weil sich nicht alles lesen ließ.",
            "すべてを読み込めなかったため、確認していません。"),

    /**
     * {@code Not settled yet}
     */
    UNSETTLED("Not settled yet", "Was noch nicht feststeht", "まだ決まっていない出来事"),

    /**
     * {@code Every moment is settled.}
     */
    UNSETTLED_NONE("Every moment is settled.", "Jeder Moment steht fest.", "すべての出来事が決まっています。"),

    /**
     * {@code Settled}
     */
    SETTLED("Settled", "Was feststeht", "決まった出来事"),

    /**
     * {@code No moment is settled yet.}
     */
    SETTLED_NONE("No moment is settled yet.", "Noch kein Moment steht fest.", "決まった出来事はまだありません。"),

    /**
     * {@code Moment}
     */
    MOMENT("Moment", "Moment", "出来事"),

    /**
     * {@code Last changed}
     */
    CHANGED("Last changed", "Zuletzt geändert", "最終更新"),

    /**
     * {@code Characters without an arc}
     */
    WITHOUT_ARC("Characters without an arc", "Figuren ohne Figurenbogen", "キャラクターアークのない人物"),

    /**
     * {@code Every character who is there has an arc.}
     */
    WITHOUT_ARC_NONE("Every character who is there has an arc.",
            "Jede Figur, die vorkommt, hat einen Figurenbogen.",
            "登場するすべての人物にキャラクターアークがあります。");

    /**
     * The English words.
     */
    private final String english;

    /**
     * The German words.
     */
    private final String german;

    /**
     * The Japanese words.
     */
    private final String japanese;

    /**
     * Creates a label.
     *
     * @param english  the English words
     * @param german   the German words
     * @param japanese the Japanese words
     */
    Label(@NotNull final String english, @NotNull final String german, @NotNull final String japanese) {
        this.english = english;
        this.german = german;
        this.japanese = japanese;
    }

    /**
     * Returns the words in a language.
     *
     * @param language the language
     * @return the words
     */
    @NotNull
    String in(@NotNull final FileLanguage language) {
        return switch (language) {
            case ENGLISH -> this.english;
            case GERMAN -> this.german;
            case JAPANESE -> this.japanese;
        };
    }
}
