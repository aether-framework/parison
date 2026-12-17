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

package de.splatgames.parison.story.api.reading;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * What a {@link Finding} points out, with its words.
 *
 * <p>No kind is a mistake and none judges the story: each says what the documents show and leaves it to the author
 * whether it matters. An open question, a slot to be asked about later and a thread without a point yet are not
 * pointed out at all.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum FindingKind {

    /**
     * A point needs a flag that no point sets and the game does not start with. Names {@code point} and {@code flag}.
     */
    FLAG_NOT_SET("flag-not-set",
            "\"{point}\" needs the flag {flag}, but no point sets it and the game does not start with it.",
            "„{point}“ braucht das Flag {flag}, aber kein Punkt setzt es, und das Spiel beginnt nicht damit.",
            "「{point}」にはフラグ {flag} が必要ですが、それを立てるポイントがなく、ゲーム開始時にも立っていません。"),

    /**
     * A point sets a flag that no point needs. Names {@code point} and {@code flag}.
     */
    FLAG_NOT_NEEDED("flag-not-needed",
            "\"{point}\" sets the flag {flag}, but no point needs it. That is fine if only the game uses it.",
            "„{point}“ setzt das Flag {flag}, aber kein Punkt braucht es. Das passt, wenn nur das Spiel es nutzt.",
            "「{point}」はフラグ {flag} を立てますが、それを必要とするポイントはありません。ゲーム側だけで使うなら問題ありません。"),

    /**
     * A point refers to a flag that is gone. Names {@code point}.
     */
    FLAG_GONE("flag-gone",
            "A flag of \"{point}\" is no longer there, or you may not see it.",
            "Ein Flag von „{point}“ gibt es nicht mehr, oder du darfst es nicht sehen.",
            "「{point}」のフラグがなくなっているか、あなたには表示できません。"),

    /**
     * A point is in no thread and no slot. Names {@code point}.
     */
    POINT_LOOSE("point-loose",
            "\"{point}\" is in no thread and no part of the story yet.",
            "„{point}“ gehört noch zu keinem Strang und keinem Abschnitt der Geschichte.",
            "「{point}」はまだどの筋にも、物語のどの場面にも入っていません。"),

    /**
     * A point is in a slot that is no longer in the story. Names {@code point}.
     */
    SLOT_GONE("slot-gone",
            "\"{point}\" was in a part that has been removed from the story.",
            "„{point}“ stand in einem Abschnitt, der aus der Geschichte entfernt wurde.",
            "「{point}」が入っていた場面は、物語から取り除かれました。"),

    /**
     * A point is in a thread that is no longer in the story. Names {@code point}.
     */
    THREAD_GONE("thread-gone",
            "\"{point}\" was in a thread that has been removed from the story.",
            "„{point}“ gehörte zu einem Strang, der aus der Geschichte entfernt wurde.",
            "「{point}」が入っていた筋は、物語から取り除かれました。"),

    /**
     * A thread has a single point. Names {@code thread} and {@code point}.
     */
    THREAD_ONE_POINT("thread-one-point",
            "The thread \"{thread}\" has only one point so far: \"{point}\".",
            "Der Strang „{thread}“ hat bisher nur einen Punkt: „{point}“.",
            "筋「{thread}」のポイントは、いまのところ「{point}」だけです。"),

    /**
     * A character is in a point and has no arc. Names {@code person} and {@code point}, the first one the character
     * is in.
     */
    PERSON_WITHOUT_ARC("person-without-arc",
            "{person} is in \"{point}\" and has no arc yet. Not everyone needs one.",
            "{person} kommt in „{point}“ vor und hat noch keinen Figurenbogen. Nicht jede Figur braucht einen.",
            "{person} は「{point}」に登場しますが、まだキャラクターアークがありません。全員に必要なわけではありません。"),

    /**
     * A character has an arc and is in no point. Names {@code person}.
     */
    PERSON_IN_NO_POINT("person-in-no-point",
            "{person} has an arc and is in no point yet.",
            "{person} hat einen Figurenbogen und kommt noch in keinem Punkt vor.",
            "{person} にはキャラクターアークがありますが、まだどのポイントにも登場していません。"),

    /**
     * A point refers to a character that is gone. Names {@code point}.
     */
    PERSON_GONE("person-gone",
            "A character of \"{point}\" is no longer there, or you may not see them.",
            "Eine Figur von „{point}“ gibt es nicht mehr, oder du darfst sie nicht sehen.",
            "「{point}」の登場人物がいなくなっているか、あなたには表示できません。"),

    /**
     * An arc refers to a character that is gone. Names {@code arc}.
     */
    ARC_PERSON_GONE("arc-person-gone",
            "The character of the arc \"{arc}\" is no longer there, or you may not see them.",
            "Die Figur zum Figurenbogen „{arc}“ gibt es nicht mehr, oder du darfst sie nicht sehen.",
            "キャラクターアーク「{arc}」の人物がいなくなっているか、あなたには表示できません。");

    /**
     * The code.
     */
    @NotNull
    private final String code;

    /**
     * The sentence in English.
     */
    @NotNull
    private final String english;

    /**
     * The sentence in German.
     */
    @NotNull
    private final String german;

    /**
     * The sentence in Japanese.
     */
    @NotNull
    private final String japanese;

    /**
     * Creates a kind.
     *
     * @param code     the code
     * @param english  the English sentence
     * @param german   the German sentence
     * @param japanese the Japanese sentence
     */
    FindingKind(@NotNull final String code,
                @NotNull final String english,
                @NotNull final String german,
                @NotNull final String japanese) {
        this.code = code;
        this.english = english;
        this.german = german;
        this.japanese = japanese;
    }

    /**
     * Returns the code that names the finding wherever it is written down.
     *
     * @return the code, for example {@code flag-not-set}; it never changes
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the sentence with a slot such as <code>{point}</code> for each name.
     *
     * @return the sentence in English, German and Japanese
     */
    @NotNull
    public LocalizedText words() {
        return LocalizedText.of(this.english, Map.of("de", this.german, "ja", this.japanese));
    }
}
