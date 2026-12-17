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

package de.splatgames.parison.glazz2d.font.layout;

import org.jetbrains.annotations.NotNull;

/**
 * The Japanese line rules (kinsoku shori) the game keeps: closing punctuation, small kana and the prolonged sound
 * mark never start a line, opening brackets never end one. The table holds the full-width marks and their Latin
 * counterparts, so mixed text follows the same rules.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class Kinsoku {

    /**
     * The characters no line starts with.
     */
    public static final String NO_START = "、。，．！？」』）〉》】ー…‥・ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮ!?,.:;)";

    /**
     * The characters no line ends with.
     */
    public static final String NO_END = "「『（〈《【(";

    /**
     * Prevents instances; the class only has static methods.
     */
    private Kinsoku() {
    }

    /**
     * Tells whether a line may start with a character.
     *
     * @param codePoint the character
     * @return whether it may start a line
     */
    public static boolean mayStart(final int codePoint) {
        return NO_START.indexOf(codePoint) < 0;
    }

    /**
     * Tells whether a line may end with a character.
     *
     * @param codePoint the character
     * @return whether it may end a line
     */
    public static boolean mayEnd(final int codePoint) {
        return NO_END.indexOf(codePoint) < 0;
    }

    /**
     * Tells whether breaking before a character keeps the rules; the line before ends with its last character that
     * is no space.
     *
     * @param chars the paragraph's code points
     * @param at    the character the new line would start with, greater than 0
     * @return whether the break keeps the rules
     */
    static boolean allows(@NotNull final int[] chars, final int at) {
        int last = at - 1;
        while (last > 0 && chars[last] == ' ') {
            last--;
        }
        return mayStart(chars[at]) && mayEnd(chars[last]);
    }
}
