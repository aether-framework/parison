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

package de.splatgames.parison.dialog.export;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.dialog.play.TalkServices;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.Services;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.jetbrains.annotations.NotNull;

/**
 * Builds the project an export runs in, and made-up texts and storing orders for the seeded tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportCases {

    /**
     * The languages the made-up texts are in.
     */
    static final List<String> LANGUAGES = List.of("en", "de", "ja");

    /**
     * The kinds of nodes the made-up conversations use.
     */
    static final Extensions KINDS = Extensions.from(Talk.KINDS.stream()
            .map(kind -> Contributed.of(DialogApi.NODE_KINDS, ModuleId.of("toy.nodes"), kind)).toList());

    /**
     * Not instantiable.
     */
    private ExportCases() {
    }

    /**
     * Returns the context of a project that holds one conversation with texts.
     *
     * @param dialog the conversation
     * @param texts  its texts by place, then by language
     * @return the context
     */
    @NotNull
    static FormatContext project(@NotNull final Dialog dialog, @NotNull final Map<String, Map<String, String>> texts) {
        return context(List.of(new ProjectDocument<>(DialogApi.TYPE, "0193b0a0-0000-7000-8000-00000000d1a1", "Talk",
                dialog)), TalkServices.playing().with(texts));
    }

    /**
     * Returns the context of a project.
     *
     * @param documents its documents
     * @param services  its services
     * @return the context
     */
    @NotNull
    static FormatContext context(@NotNull final List<ProjectDocument<?>> documents, @NotNull final Services services) {
        return FormatContext.of(KINDS, ProjectDocuments.of(documents), services);
    }

    /**
     * Makes up texts for a conversation: most places have words in some languages, some are blank or missing, and some
     * belong to nodes the module does not know or to nodes that are gone.
     *
     * @param dialog the conversation
     * @param random where the numbers come from
     * @return the texts by place, then by language, in an order of their own
     */
    @NotNull
    static Map<String, Map<String, String>> texts(@NotNull final DialogDocument dialog, @NotNull final Random random) {
        final Map<String, Map<String, String>> texts = new LinkedHashMap<>();
        for (final DialogNode node : dialog.nodes()) {
            final List<String> slots = new ArrayList<>(List.of(TextNames.ofLine(node.id()),
                    TextNames.ofAnswer(node.id(), "a"), TextNames.ofAnswer(node.id(), "b"),
                    TextNames.ofAdded(node.id(), "w0")));
            for (final String slot : slots) {
                if (random.nextInt(4) == 0) {
                    continue;
                }
                final Map<String, String> words = new HashMap<>();
                for (final String language : LANGUAGES) {
                    switch (random.nextInt(5)) {
                        case 0 -> words.put(language, " ");
                        case 1 -> {
                            // Not written in this language.
                        }
                        default -> words.put(language, language + " " + slot + " *\"#> " + random.nextInt(1000));
                    }
                }
                texts.put(slot, words);
            }
        }
        if (random.nextBoolean()) {
            texts.put(TextNames.ofLine("gone" + random.nextInt(9)), Map.of("en", "left behind"));
        }
        return texts;
    }

    /**
     * Stores the same conversation in another order: the nodes of each way keep their order among themselves, the
     * rest is mixed, and so are the texts.
     *
     * @param dialog the conversation
     * @param texts  its texts
     * @param random where the numbers come from
     * @return the same conversation stored differently, and its texts in another order
     */
    @NotNull
    static Map.Entry<DialogDocument, Map<String, Map<String, String>>> mixed(
            @NotNull final DialogDocument dialog, @NotNull final Map<String, Map<String, String>> texts,
            @NotNull final Random random) {
        final Map<String, List<DialogNode>> ways = new LinkedHashMap<>();
        dialog.nodes().forEach(node -> ways.computeIfAbsent(node.in().map(in -> in.node() + "/" + in.outcome())
                .orElse(""), way -> new ArrayList<>()).add(node));
        final List<List<DialogNode>> left = new ArrayList<>(ways.values());
        final List<DialogNode> nodes = new ArrayList<>();
        while (!left.isEmpty()) {
            final List<DialogNode> way = left.get(random.nextInt(left.size()));
            nodes.add(way.removeFirst());
            if (way.isEmpty()) {
                left.remove(way);
            }
        }
        final List<String> slots = new ArrayList<>(texts.keySet());
        Collections.shuffle(slots, random);
        final Map<String, Map<String, String>> again = new LinkedHashMap<>();
        slots.forEach(slot -> {
            final List<String> languages = new ArrayList<>(texts.get(slot).keySet());
            Collections.shuffle(languages, random);
            final Map<String, String> words = new LinkedHashMap<>();
            languages.forEach(language -> words.put(language, texts.get(slot).get(language)));
            again.put(slot, words);
        });
        return Map.entry(new DialogDocument(dialog.key(), dialog.note(), dialog.cast(), dialog.unread(), nodes,
                dialog.unknown()), again);
    }
}
