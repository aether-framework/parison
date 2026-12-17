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

package de.splatgames.parison.cutscene.replay.time;

import org.jetbrains.annotations.NotNull;

/**
 * How long people need to read what is said.
 *
 * <p>It is a guess for playing a scene without a player, never the length of a step: in the game a line stays until
 * the player goes on.
 *
 * @param charactersPerSecond how many letters people read in a second, more than 0
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReadingSpeed(double charactersPerSecond) {

    /**
     * The speed most people read subtitles at with ease.
     */
    @NotNull
    public static final ReadingSpeed USUAL = new ReadingSpeed(15);

    /**
     * The shortest time a line stays, in milliseconds. People first have to notice it.
     */
    public static final long SHORTEST = 1_000;

    /**
     * For how many letters a character counts that stands for a syllable or a word.
     */
    private static final double WIDE = 2.5;

    /**
     * Checks the component.
     *
     * @throws IllegalArgumentException if the speed is not a finite number above 0
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReadingSpeed {
        if (!(charactersPerSecond > 0) || !Double.isFinite(charactersPerSecond)) {
            throw new IllegalArgumentException("People read more than 0 letters a second, not " + charactersPerSecond);
        }
    }

    /**
     * Returns how long people need to read a text.
     *
     * @param text the text as the player sees it
     * @return the milliseconds, 0 for a text without anything to read
     */
    public long millis(@NotNull final String text) {
        final String shown = text.strip();
        if (shown.isEmpty()) {
            return 0;
        }
        final double letters = shown.codePoints().mapToDouble(letter -> isWide(letter) ? WIDE : 1).sum();
        return Math.clamp(Math.round(letters / this.charactersPerSecond * 1_000), SHORTEST, Lengths.MAX_MILLIS);
    }

    /**
     * Tells whether a character stands for a syllable or a word.
     *
     * @param letter the character
     * @return whether it belongs to the Chinese, Japanese or Korean script
     */
    private static boolean isWide(final int letter) {
        return switch (Character.UnicodeScript.of(letter)) {
            case HAN, HIRAGANA, KATAKANA, HANGUL -> true;
            default -> false;
        };
    }
}
