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

package de.splatgames.parison.server.content.problem.service;

import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.server.common.json.JsonText;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Stores the translations of a problem's message as JSON text and fills their slots for one reader.
 *
 * <p>A check may write its message in several languages; the browser shows each person the one that fits the language
 * they chose. Every translation keeps the slots of the message and is filled exactly like it, so a translation never
 * shows a mention's words to someone who may not see them. Where a mention's hidden words are Parison's neutral
 * default, a German or Japanese translation reads them in its own language. A row whose translations do not read back
 * is shown with its message alone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProblemTranslations {

    /**
     * The neutral hidden words of a mention in the languages Parison speaks besides English.
     */
    @NotNull
    @Unmodifiable
    private static final Map<String, String> HIDDEN = Map.of("de", "ein Dokument, das du nicht sehen kannst",
            "ja", "表示できないドキュメント");

    /**
     * Not instantiated.
     */
    private ProblemTranslations() {
    }

    /**
     * Writes the translations of a problem as JSON text.
     *
     * @param translations the messages by language tag
     * @return the text, or {@code null} for none
     */
    @Nullable
    static String write(@NotNull final Map<String, String> translations) {
        if (translations.isEmpty()) {
            return null;
        }
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        new TreeMap<>(translations).forEach(node::put);
        return JsonText.write(node);
    }

    /**
     * Fills the slots of every stored translation for one reader.
     *
     * @param translations the stored translations as JSON text, or {@code null} for none
     * @param mentions     the stored mentions as JSON text, or {@code null} for none
     * @param reads        tells whether the reader may read a document, by its id
     * @return the messages as the reader reads them, by language tag; empty for none, for a damaged row and for a
     *         problem withheld from the reader
     */
    @NotNull
    @Unmodifiable
    static Map<String, String> render(@Nullable final String translations,
                                      @Nullable final String mentions,
                                      @NotNull final Predicate<String> reads) {
        if (translations == null) {
            return Map.of();
        }
        final Map<String, String> rendered = new TreeMap<>();
        try {
            final JsonNode node = JsonText.read(translations);
            for (final Map.Entry<String, JsonNode> entry : node.properties()) {
                final String tag = entry.getKey();
                final Optional<String> text = ProblemMentions.render(entry.getValue().asString(),
                        hiddenIn(mentions, tag), reads);
                if (text.isEmpty()) {
                    return Map.of();
                }
                rendered.put(tag, text.get());
            }
        } catch (final RuntimeException damaged) {
            return Map.of();
        }
        return Collections.unmodifiableMap(rendered);
    }

    /**
     * Rewrites stored mentions so that Parison's neutral hidden words read in a language.
     *
     * @param mentions the stored mentions as JSON text, or {@code null} for none
     * @param tag      the language tag of the translation
     * @return the mentions as JSON text, or {@code null} for none
     */
    @Nullable
    private static String hiddenIn(@Nullable final String mentions, @NotNull final String tag) {
        final int cut = tag.indexOf('-');
        final String words = HIDDEN.get((cut < 0 ? tag : tag.substring(0, cut)).toLowerCase(Locale.ROOT));
        if (mentions == null || words == null) {
            return mentions;
        }
        final JsonNode array = JsonText.read(mentions);
        for (final JsonNode mention : array) {
            final JsonNode hidden = mention.get("hidden");
            if (hidden != null && Mention.HIDDEN.equals(hidden.asString()) && mention instanceof ObjectNode object) {
                object.put("hidden", words);
            }
        }
        return JsonText.write(array);
    }
}
