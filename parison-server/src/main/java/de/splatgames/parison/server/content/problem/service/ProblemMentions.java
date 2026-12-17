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
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.server.common.json.JsonText;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Stores the mentions of a problem as JSON text and fills a stored message's slots for one reader.
 *
 * <p>A check names other documents only through mentions; the stored message keeps its slots, and each reader reads
 * them filled with what that reader may see. A row whose mentions do not read back is shown as if every mention
 * were withheld, so a damaged row never shows a slot's words to someone who may not see them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProblemMentions {

    /**
     * Not instantiated.
     */
    private ProblemMentions() {
    }

    /**
     * Writes the mentions of a problem as JSON text.
     *
     * @param mentions the mentions
     * @return the text, or {@code null} for none
     */
    @Nullable
    static String write(@NotNull final List<Mention> mentions) {
        if (mentions.isEmpty()) {
            return null;
        }
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final Mention mention : mentions) {
            final ObjectNode node = array.addObject();
            node.put("key", mention.key());
            node.put("document", mention.document().id());
            node.put("text", mention.text());
            if (mention.hidden() != null) {
                node.put("hidden", mention.hidden());
            }
        }
        return JsonText.write(array);
    }

    /**
     * Fills the slots of a stored message for one reader.
     *
     * @param message  the stored message with its slots
     * @param mentions the stored mentions as JSON text, or {@code null} for none
     * @param reads    tells whether the reader may read a document, by its id
     * @return the message as the reader reads it, or empty if the problem is withheld from the reader
     */
    @NotNull
    static Optional<String> render(@NotNull final String message, @Nullable final String mentions,
                                   @NotNull final Predicate<String> reads) {
        if (mentions == null) {
            return Optional.of(message);
        }
        final List<Mention> read;
        try {
            read = read(mentions);
        } catch (final RuntimeException damaged) {
            return Optional.empty();
        }
        return Mention.render(message, read, ref -> reads.test(ref.id()));
    }

    /**
     * Reads stored mentions.
     *
     * @param text the mentions as JSON text
     * @return the mentions
     * @throws RuntimeException if the text does not read as mentions
     */
    @NotNull
    @Unmodifiable
    private static List<Mention> read(@NotNull final String text) {
        final List<Mention> mentions = new ArrayList<>();
        for (final JsonNode node : JsonText.read(text)) {
            final JsonNode hidden = node.get("hidden");
            mentions.add(new Mention(node.get("key").asString(), DocumentRef.of(node.get("document").asString()),
                    node.get("text").asString(), hidden == null || hidden.isNull() ? null : hidden.asString()));
        }
        return List.copyOf(mentions);
    }
}
