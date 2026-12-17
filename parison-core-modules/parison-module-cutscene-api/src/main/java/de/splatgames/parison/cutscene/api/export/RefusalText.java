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

package de.splatgames.parison.cutscene.api.export;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * Writes why an engine does not play a scene, as one short text in each language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RefusalText {

    /**
     * How many steps a reason names.
     */
    private static final int MAX_STEPS = 5;

    /**
     * English.
     */
    @NotNull
    private static final Words ENGLISH = new Words("en", "%s does not play: ", "; ", " (step %s)", " (steps %s)",
            ", ", "; %d more");

    /**
     * German.
     */
    @NotNull
    private static final Words GERMAN = new Words("de", "%s spielt nicht ab: ", "; ", " (Schritt %s)",
            " (Schritte %s)", ", ", "; %d weitere");

    /**
     * Japanese.
     */
    @NotNull
    private static final Words JAPANESE = new Words("ja", "%sで再生できません：", "、", "（ステップ%s）", "（ステップ%s）", "・",
            "、ほか%d件");

    /**
     * Not instantiable.
     */
    private RefusalText() {
    }

    /**
     * Writes the text.
     *
     * @param title   the name of the engine
     * @param refused what it does not play, at least one
     * @param order   the ids of all steps in order, from which the numbers come
     * @return the text in every language
     */
    @NotNull
    static LocalizedText of(@NotNull final LocalizedText title, @NotNull final List<SceneFinding> refused,
                            @NotNull final List<String> order) {
        return LocalizedText.of(write(ENGLISH, title, refused, order),
                Map.of("de", write(GERMAN, title, refused, order), "ja", write(JAPANESE, title, refused, order)));
    }

    /**
     * Returns a text made of other texts, cut where it gets too long.
     *
     * @param english  the text in English
     * @param german   the text in German
     * @param japanese the text in Japanese
     * @return the text in every language
     */
    @NotNull
    static LocalizedText of(@NotNull final String english, @NotNull final String german,
                            @NotNull final String japanese) {
        return LocalizedText.of(shortened(english), Map.of("de", shortened(german), "ja", shortened(japanese)));
    }

    /**
     * Writes the text in one language, naming as many reasons as fit.
     *
     * @param words   the language
     * @param title   the name of the engine
     * @param refused what it does not play
     * @param order   the ids of all steps in order
     * @return the text, not longer than a {@link LocalizedText} may be
     */
    @NotNull
    private static String write(@NotNull final Words words, @NotNull final LocalizedText title,
                                @NotNull final List<SceneFinding> refused, @NotNull final List<String> order) {
        final StringBuilder text = new StringBuilder(words.head.formatted(title.in(words.tag)));
        for (int index = 0; index < refused.size(); index++) {
            final int left = refused.size() - index - 1;
            final String reason = (index == 0 ? "" : words.between) + reason(words, refused.get(index), order);
            final String more = left == 0 ? "" : words.more.formatted(left);
            if (index > 0 && text.length() + reason.length() + more.length() > LocalizedText.MAX_LENGTH) {
                return shortened(text.append(words.more.formatted(left + 1)).toString());
            }
            text.append(reason);
        }
        return shortened(text.toString());
    }

    /**
     * Writes one reason.
     *
     * @param words   the language
     * @param finding what the engine does not play
     * @param order   the ids of all steps in order
     * @return what it is, and the numbers of the steps
     */
    @NotNull
    private static String reason(@NotNull final Words words, @NotNull final SceneFinding finding,
                                 @NotNull final List<String> order) {
        final List<String> steps = finding.steps();
        final String what = finding.what().in(words.tag);
        if (steps.isEmpty()) {
            return what;
        }
        final String numbers = steps.stream().limit(MAX_STEPS).map(step -> String.valueOf(order.indexOf(step) + 1))
                .collect(Collectors.joining(words.comma)) + (steps.size() > MAX_STEPS ? " …" : "");
        return what + (steps.size() == 1 ? words.step : words.steps).formatted(numbers);
    }

    /**
     * Cuts a text that is too long, as a title of a module may make it.
     *
     * @param text the text
     * @return the text, or its start
     */
    @NotNull
    private static String shortened(@NotNull final String text) {
        if (text.length() <= LocalizedText.MAX_LENGTH) {
            return text;
        }
        final int end = LocalizedText.MAX_LENGTH - 1;
        return text.substring(0, Character.isHighSurrogate(text.charAt(end - 1)) ? end - 1 : end) + "…";
    }

    /**
     * The words of a language.
     *
     * @param tag     the language tag
     * @param head    the start, with the name of the engine
     * @param between stands between two reasons
     * @param step    names one step
     * @param steps   names several steps
     * @param comma   stands between two numbers
     * @param more    says how many reasons did not fit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Words(@NotNull String tag, @NotNull String head, @NotNull String between, @NotNull String step,
                         @NotNull String steps, @NotNull String comma, @NotNull String more) {
    }
}
