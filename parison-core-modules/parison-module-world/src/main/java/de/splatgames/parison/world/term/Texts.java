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

package de.splatgames.parison.world.term;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Builds the sentences the world explains conditions with, in English, German and Japanese.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Texts {

    /**
     * Not instantiable.
     */
    private Texts() {
        // Utility class.
    }

    /**
     * Returns a sentence in three languages.
     *
     * @param english  the English sentence, the fallback
     * @param german   the German sentence
     * @param japanese the Japanese sentence
     * @return the text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static LocalizedText of(@NotNull final String english, @NotNull final String german,
                                   @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }

    /**
     * Writes a minute of the game day as a clock time, past 24:00 for the hours after midnight of a day that ends
     * later.
     *
     * @param minute the minute after the midnight the game day starts on
     * @return the time, such as {@code 07:30} or {@code 26:00}
     */
    @NotNull
    public static String clock(final int minute) {
        return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }
}
