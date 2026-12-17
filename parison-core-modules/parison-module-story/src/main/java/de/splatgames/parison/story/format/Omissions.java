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

import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.reading.FlagName;
import de.splatgames.parison.story.api.reading.PersonName;
import de.splatgames.parison.story.api.reading.Presence;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Collects what a file lacks, to say it at the top of the file. It tells how much is missing and never what it is
 * called, because a person who may not see something is not told its name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Omissions {

    /**
     * What is missing and how often; 0 for a sentence that needs no number.
     */
    private final Map<Label, Integer> missing = new EnumMap<>(Label.class);

    /**
     * The characters and flags already counted.
     */
    private final Set<Object> counted = new HashSet<>();

    /**
     * Creates a collection with nothing missing.
     */
    Omissions() {
    }

    /**
     * Notes something that needs no number.
     *
     * @param what the sentence
     */
    void tell(@NotNull final Label what) {
        this.missing.put(what, 0);
    }

    /**
     * Notes how often something is missing.
     *
     * @param what  what is missing
     * @param count how often; nothing is noted for 0
     */
    void count(@NotNull final Label what, final int count) {
        if (count > 0) {
            this.missing.merge(what, count, Integer::sum);
        }
    }

    /**
     * Notes a character without a name, each one once.
     *
     * @param person the character
     */
    void person(@NotNull final PersonName person) {
        if (person.presence() != Presence.FOUND && this.counted.add(person.character())) {
            this.count(person.presence() == Presence.GONE ? Label.PEOPLE_GONE : Label.PEOPLE_UNAVAILABLE, 1);
        }
    }

    /**
     * Notes a flag without a name, each one once.
     *
     * @param flag the flag
     */
    void flag(@NotNull final FlagName flag) {
        if (flag.presence() != Presence.FOUND && this.counted.add(flag.flag())) {
            this.count(flag.presence() == Presence.GONE ? Label.FLAGS_GONE : Label.FLAGS_UNAVAILABLE, 1);
        }
    }

    /**
     * Notes what a newer version wrote that this one does not understand.
     *
     * @param kept the fields that were only carried along
     */
    void newer(@NotNull final KeptFields kept) {
        if (!kept.fields().isEmpty()) {
            this.tell(Label.NEWER);
        }
    }

    /**
     * Returns what is missing in words, in an order that only depends on what is missing.
     *
     * @param language the language
     * @return a line for each, none if the file is complete
     */
    @NotNull
    List<String> lines(@NotNull final FileLanguage language) {
        final List<String> lines = new ArrayList<>();
        this.missing.forEach((what, count) -> lines.add(
                count == 0 ? what.in(language) : what.in(language) + language.colon() + " " + count));
        return lines;
    }
}
