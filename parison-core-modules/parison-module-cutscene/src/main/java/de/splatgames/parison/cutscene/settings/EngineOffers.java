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

package de.splatgames.parison.cutscene.settings;

import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.module.api.LocalizedText;
import java.util.TreeMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Describes the engines a project can export scenes to, so that the browser offers the size of their picture in the
 * project's settings.
 *
 * <p>The browser reads the descriptions of {@code core.cutscene/formats@1}. A description holds {@code format}, the
 * name of the format; {@code title}, the engine's name under {@code en} and then its translations by language tag;
 * and {@code picture} with {@code width} and {@code height} where the engine says how much of a map it shows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EngineOffers {

    /**
     * Not instantiable.
     */
    private EngineOffers() {
    }

    /**
     * Describes one format.
     *
     * @param format the format an add-on contributes
     * @return its description, a new object
     * @throws NullPointerException if {@code format} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static ObjectNode describe(@NotNull final SceneFormat format) {
        final SceneTarget target = format.target();
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("format", target.format());
        node.set("title", words(target.title()));
        target.picture().ifPresent(picture -> node.putObject("picture").put("width", picture.width())
                .put("height", picture.height()));
        return node;
    }

    /**
     * Writes a text in all its languages.
     *
     * @param text the text
     * @return the text by language tag, {@code en} first
     */
    @NotNull
    private static ObjectNode words(@NotNull final LocalizedText text) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode().put("en", text.text());
        new TreeMap<>(text.translations()).forEach((tag, translated) -> {
            if (!"en".equals(tag)) {
                node.put(tag, translated);
            }
        });
        return node;
    }
}
