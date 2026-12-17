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

package de.splatgames.parison.translation.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The input of {@link TranslationAgents#TRANSLATIONS_REVIEW}: verdicts on translations, each naming the text it judged.
 *
 * <p>Approving a translation makes it approved, confirmed and written from the source text the item names, as a
 * reviewer's approval in Parison does; sending it back makes it a draft again with the reason shown to its translator.
 * Source texts are not reviewed. An item whose {@code text} is no longer the stored text is refused, with the whole
 * call.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param table the id of the table
 * @param items the verdicts
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReviewTranslations(
        @ToolField("Id of the translation table, as strings_read returned it") @NotNull String table,
        @ToolField(value = "The verdicts, at most 50 per call", maxItems = 50)
        @NotNull @Unmodifiable List<Item> items) {

    /**
     * Validates the components and copies the items.
     *
     * @throws NullPointerException if a component or an item is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReviewTranslations {
        Objects.requireNonNull(table, "table");
        items = List.copyOf(items);
    }

    /**
     * What a review decides about a translation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Verdict {

        /**
         * The translation is right: it is approved as it stands.
         */
        APPROVE,

        /**
         * The translation needs work: it goes back to its translator as a draft, with the reason.
         */
        SEND_BACK
    }

    /**
     * One verdict.
     *
     * @param entry    the string's id
     * @param language the language code of the translation
     * @param text     the translation judged, exactly as read
     * @param verdict  the verdict
     * @param source   the source text the translation was judged against, exactly as read; needed to approve
     * @param reason   why the translation goes back, shown to its translator; empty for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Item(
            @ToolField("Id of the string, the entry strings_read returned") @NotNull String entry,
            @ToolField(value = "Language code of the translation", maxLength = 35, example = "ja")
            @NotNull String language,
            @ToolField(value = "The translation judged, exactly as strings_read returned it", maxLength = 10_000)
            @NotNull String text,
            @ToolField(value = "APPROVE when the translation is right, SEND_BACK when it needs work",
                    example = "APPROVE")
            @NotNull Verdict verdict,
            @ToolField(value = "The source text the translation was judged against, exactly as strings_read returned "
                    + "it; needed to approve", maxLength = 10_000)
            @NotNull Optional<String> source,
            @ToolField(value = "Why the translation goes back, shown to its translator", maxLength = 1_000)
            @NotNull Optional<String> reason) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(entry, "entry");
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(verdict, "verdict");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(reason, "reason");
        }
    }
}
