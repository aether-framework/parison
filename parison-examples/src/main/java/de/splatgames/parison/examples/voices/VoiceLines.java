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

package de.splatgames.parison.examples.voices;

import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.TranslationApi;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How the example voices module looks up the lines it records through Translation's service. Like
 * {@link VoiceFileColumn}, it refers to Translation's API, so only code that runs when Translation is there calls it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class VoiceLines {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private VoiceLines() {
    }

    /**
     * Returns every string with the greeting's key that the exporting person may see.
     *
     * @param context the context of an export
     * @return the strings, empty when Translation is not there or publishes no version 1.x of the service
     */
    @NotNull
    @Unmodifiable
    public static List<StringInfo> greetings(@NotNull final FormatContext context) {
        // @start region="findTranslationStrings"
        final List<StringInfo> greetings = context.services().find(TranslationApi.STRINGS, "^1.0")
                .map(strings -> strings.find("quest.greeting"))
                .orElse(List.of());
        // @end
        return greetings;
    }
}
