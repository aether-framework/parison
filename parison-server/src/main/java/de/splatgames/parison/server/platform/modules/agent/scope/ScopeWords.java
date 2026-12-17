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

package de.splatgames.parison.server.platform.modules.agent.scope;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IllformedLocaleException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Says scope values in words an agent reads, for the sentences that tell it what a limit allows.
 *
 * <p>A value that is a language tag Java knows reads as the language's English name with the tag, such as
 * {@code Japanese (ja)}, because the scope agents meet most is the language of a translation; any other value is
 * quoted as it is. Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScopeWords {

    /**
     * Not instantiable.
     */
    private ScopeWords() {
    }

    /**
     * Says one value.
     *
     * @param value the value's id
     * @return the words, such as {@code Japanese (ja)} or {@code "night"}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static String value(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        try {
            final Locale locale = new Locale.Builder().setLanguageTag(value).build();
            final String name = locale.getDisplayName(Locale.ENGLISH);
            if (!locale.getLanguage().isEmpty() && !name.isBlank() && !name.equalsIgnoreCase(value)
                    && !name.equalsIgnoreCase(locale.getLanguage())) {
                return name + " (" + value + ")";
            }
        } catch (final IllformedLocaleException notATag) {
            // Not a language tag: quoted below.
        }
        return "“" + value + "”";
    }

    /**
     * Says several values as a list in words.
     *
     * @param values the values' ids, in the order to say them
     * @return the words, such as {@code Japanese (ja) and Korean (ko)}; {@code no value} for none
     * @throws NullPointerException if {@code values} or a value is {@code null}
     */
    @NotNull
    public static String values(@NotNull final Collection<String> values) {
        final List<String> words = new ArrayList<>();
        for (final String value : values) {
            words.add(value(value));
        }
        return switch (words.size()) {
            case 0 -> "no value";
            case 1 -> words.getFirst();
            default -> String.join(", ", words.subList(0, words.size() - 1)) + " and " + words.getLast();
        };
    }
}
