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

package de.splatgames.parison.dialog.example;

import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The conversations a person can copy to see how one is built: a greeting, a small quest with a condition and a
 * change, and a hub whose answers lead back to it.
 *
 * <p>Each speaks with an extra and the player only and needs no world document, so it works in any project. Its words
 * are written in English, German and Japanese.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum DialogExample {

    /**
     * A guard greets the player at the gate: three lines and an end.
     */
    GREETING {
        @Override
        void write(@NotNull final Draft draft) {
            draft.names(words("Greeting at the gate", "Begrüßung am Tor", "門でのあいさつ"),
                    words("Gate guard", "Torwache", "門番"));
            draft.line("hello", null, "Halt! Who goes there at this hour?", "Halt! Wer kommt da zu dieser Stunde?",
                    "止まれ！こんな時間に誰だ？");
            draft.line("traveler", null, "Just a traveler looking for a warm bed.",
                    "Nur jemand auf der Durchreise, der ein warmes Bett sucht.", "暖かい寝床を探している旅の者です。");
            draft.line("welcome", null, "Then welcome to Harrowford. The inn is up the hill.",
                    "Dann willkommen in Harrowford. Das Gasthaus liegt oben am Hügel.", "ならハロウフォードへようこそ。宿は丘の上だ。");
            draft.node("over", null, new NodeBody.End());
        }
    },

    /**
     * A lamplighter asks for help: the player's answer moves the clock, and an if asks whether it is evening.
     */
    QUEST {
        @Override
        void write(@NotNull final Draft draft) {
            draft.names(words("The lost lamp", "Die verlorene Laterne", "なくしたランタン"),
                    words("Lamplighter", "Laternenanzünderin", "点灯夫"));
            draft.line("ask", null, "I dropped my lamp in the old well. Could you fetch it for me?",
                    "Mir ist meine Laterne in den alten Brunnen gefallen. Holst du sie mir?",
                    "古い井戸にランタンを落としてしまった。取ってきてくれないか？");
            draft.choice("offer", null, List.of(
                    Answer.builder("accept").effects(List.of(Effect.time(20 * 60))).build(),
                    Answer.builder("refuse").build()));
            draft.text(TextNames.ofAnswer("offer", "accept"), "I'll climb down and get it.",
                    "Ich klettere hinunter und hole sie.", "降りて取ってくるよ。");
            draft.text(TextNames.ofAnswer("offer", "refuse"), "Not today, sorry.", "Heute nicht, tut mir leid.",
                    "今日はやめておくよ。");
            draft.line("thanks", Within.of("offer", "accept"), "Bless you. It will be dark by the time you are back.",
                    "Danke dir. Wenn du zurück bist, ist es dunkel.", "ありがとう。戻る頃には暗くなっているだろう。");
            draft.line("sigh", Within.of("offer", "refuse"), "Then the street stays dark tonight.",
                    "Dann bleibt die Straße heute Nacht dunkel.", "では今夜、通りは暗いままだ。");
            draft.node("evening", null, new NodeBody.IfBlock(Terms.time(18 * 60, 24 * 60)));
            draft.line("lit", Within.of("evening", Within.THEN), "Look, the first lamp is burning again.",
                    "Sieh nur, die erste Laterne brennt wieder.", "見て、最初の灯りがまたともった。");
            draft.line("dusk", Within.of("evening", Within.OTHERWISE), "Come back at dusk, when the lamps are lit.",
                    "Komm in der Dämmerung wieder, wenn die Laternen brennen.", "灯りがともる夕暮れにまた来てくれ。");
            draft.node("over", null, new NodeBody.End());
        }
    },

    /**
     * An innkeeper offers topics; two of them jump back to the topics, one of them only once, the third ends it.
     */
    HUB {
        @Override
        void write(@NotNull final Draft draft) {
            draft.names(words("At the inn", "Im Gasthaus", "宿屋にて"), words("Innkeeper", "Wirtin", "宿の主人"));
            draft.line("greet", null, "What can I do for you, friend?", "Was kann ich für dich tun?", "何にしましょう？");
            draft.choice("topics", null, List.of(Answer.builder("room").build(),
                    Answer.builder("rumor").once(true).build(), Answer.builder("bye").build()));
            draft.text(TextNames.ofAnswer("topics", "room"), "Do you have a room?", "Hast du ein Zimmer frei?",
                    "部屋は空いてる？");
            draft.text(TextNames.ofAnswer("topics", "rumor"), "Heard any news?", "Gibt es Neuigkeiten?", "何か噂は？");
            draft.text(TextNames.ofAnswer("topics", "bye"), "Good night.", "Gute Nacht.", "おやすみ。");
            draft.line("room_line", Within.of("topics", "room"), "One left, under the roof. Mind your head.",
                    "Eins noch, unterm Dach. Pass auf deinen Kopf auf.", "屋根裏に一部屋だけ。頭上に気をつけて。");
            draft.node("room_back", Within.of("topics", "room"), new NodeBody.Jump("topics"));
            draft.line("rumor_line", Within.of("topics", "rumor"), "They say the old well sings at night.",
                    "Man sagt, der alte Brunnen singt nachts.", "古い井戸が夜に歌うって話だよ。");
            draft.node("rumor_back", Within.of("topics", "rumor"), new NodeBody.Jump("topics"));
            draft.line("bye_line", Within.of("topics", "bye"), "Sleep well.", "Schlaf gut.", "ゆっくりお休み。");
            draft.node("over", Within.of("topics", "bye"), new NodeBody.End());
        }
    };

    /**
     * The participant id of the one who speaks to the player.
     */
    @NotNull
    public static final String SPEAKER = "speaker";

    /**
     * The participant id of the player.
     */
    @NotNull
    public static final String PLAYER = "player";

    /**
     * Returns the conversation's name.
     *
     * @return the name in English, German and Japanese
     */
    @NotNull
    public LocalizedText title() {
        return this.drafted().title;
    }

    /**
     * Returns the name of the extra who speaks to the player.
     *
     * @return the name in English, German and Japanese
     */
    @NotNull
    public LocalizedText speaker() {
        return this.drafted().speaker;
    }

    /**
     * Returns the example's steps, in stored order, with the ids it is written with.
     *
     * @return the steps
     */
    @NotNull
    @Unmodifiable
    public List<DialogNode> nodes() {
        return List.copyOf(this.drafted().nodes);
    }

    /**
     * Returns the example's words by text name, then by language tag.
     *
     * @return the words in English, German and Japanese
     */
    @NotNull
    @Unmodifiable
    public Map<String, LocalizedText> texts() {
        return Map.copyOf(this.drafted().texts);
    }

    /**
     * Writes the example into a new draft.
     *
     * @return the draft
     */
    @NotNull
    private Draft drafted() {
        final Draft draft = new Draft();
        this.write(draft);
        return draft;
    }

    /**
     * Writes the example's steps and words.
     *
     * @param draft where they are written
     */
    abstract void write(@NotNull final Draft draft);

    /**
     * Makes a text in three languages.
     *
     * @param english  the English words
     * @param german   the German words
     * @param japanese the Japanese words
     * @return the text
     */
    @NotNull
    private static LocalizedText words(@NotNull final String english, @NotNull final String german,
                                       @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }

    /**
     * Gathers the steps and words of an example while it is written.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Draft {

        /**
         * The steps so far, in stored order.
         */
        @NotNull
        private final List<DialogNode> nodes = new ArrayList<>();

        /**
         * The words so far by text name.
         */
        @NotNull
        private final Map<String, LocalizedText> texts = new LinkedHashMap<>();

        /**
         * The conversation's name.
         */
        @NotNull
        private LocalizedText title = LocalizedText.of("Example");

        /**
         * The name of the extra who speaks to the player.
         */
        @NotNull
        private LocalizedText speaker = LocalizedText.of("Extra");

        /**
         * Starts an empty draft.
         */
        Draft() {
            // Nothing written yet.
        }

        /**
         * Names the conversation and the extra who speaks to the player.
         *
         * @param name  the conversation's name
         * @param extra the extra's name
         */
        void names(@NotNull final LocalizedText name, @NotNull final LocalizedText extra) {
            this.title = name;
            this.speaker = extra;
        }

        /**
         * Adds a step.
         *
         * @param id   the step's id
         * @param in   where it lies, or {@code null} at the top
         * @param body what it does
         */
        void node(@NotNull final String id, @Nullable final Within in, @NotNull final NodeBody body) {
            this.nodes.add(new DialogNode(id, Optional.ofNullable(in), Optional.empty(), body, Map.of()));
        }

        /**
         * Adds a line; the player says it when its id is {@code traveler}, the extra otherwise.
         *
         * @param id       the step's id
         * @param in       where it lies, or {@code null} at the top
         * @param english  the English words
         * @param german   the German words
         * @param japanese the Japanese words
         */
        void line(@NotNull final String id, @Nullable final Within in, @NotNull final String english,
                  @NotNull final String german, @NotNull final String japanese) {
            this.node(id, in, new NodeBody.Said(Line.builder().speaker("traveler".equals(id) ? PLAYER : SPEAKER)
                    .build()));
            this.text(TextNames.ofLine(id), english, german, japanese);
        }

        /**
         * Adds a choice of the player.
         *
         * @param id      the step's id
         * @param in      where it lies, or {@code null} at the top
         * @param answers the answers
         */
        void choice(@NotNull final String id, @Nullable final Within in, @NotNull final List<Answer> answers) {
            this.node(id, in, new NodeBody.Asked(Choice.builder().answers(answers).build()));
        }

        /**
         * Adds the words of a text.
         *
         * @param name     the text's name
         * @param english  the English words
         * @param german   the German words
         * @param japanese the Japanese words
         */
        void text(@NotNull final String name, @NotNull final String english, @NotNull final String german,
                  @NotNull final String japanese) {
            this.texts.put(name, words(english, german, japanese));
        }
    }
}
