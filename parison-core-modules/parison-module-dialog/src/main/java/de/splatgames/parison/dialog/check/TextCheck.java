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
package de.splatgames.parison.dialog.check;

import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.translation.api.TranslationApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Checks the texts of a conversation: those nobody has written, and those too long for their place.
 *
 * <p>The texts are kept by the Translation module. When it does not tell them, nothing is said about them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextCheck {

    /**
     * Not instantiable.
     */
    private TextCheck() {
    }

    /**
     * Checks the texts of every node that has a place.
     *
     * @param document the conversation
     * @param outline  its nodes
     * @param context  knows the texts
     * @param findings gets the problems
     */
    static void check(@NotNull final ProjectDocument<Dialog> document, @NotNull final Outline outline,
                      @NotNull final CheckContext context, @NotNull final Findings findings) {
        context.services().find(TranslationApi.STRINGS)
                .flatMap(strings -> strings.owned(DocumentRef.of(document.id()))).ifPresent(texts -> {
                    for (final Outline.Node node : outline.order()) {
                        for (final TextSlot slot : slots(node)) {
                            check(node.id(), slot, texts.getOrDefault(slot.name(), Map.of()), findings);
                        }
                    }
                });
    }

    /**
     * Returns the texts of a node.
     *
     * @param node the node
     * @return each with its name in the conversation
     */
    @NotNull
    @Unmodifiable
    private static List<TextSlot> slots(@NotNull final Outline.Node node) {
        return switch (node.node().body()) {
            case NodeBody.Said ignored -> List.of(TextSlot.builder(TextNames.ofLine(node.id())).build());
            case NodeBody.Asked(var choice) -> choice.answers().stream()
                    .map(answer -> TextSlot.builder(TextNames.ofAnswer(node.id(), answer.id())).build()).toList();
            case NodeBody.Added ignored -> {
                final List<TextSlot> slots = new ArrayList<>();
                node.meaning().ifPresent(meaning -> meaning.texts().forEach(text -> {
                    final TextSlot.Builder slot = TextSlot.builder(TextNames.ofAdded(node.id(), text.name()));
                    text.maxLength().ifPresent(slot::maxLength);
                    slots.add(slot.build());
                }));
                yield slots;
            }
            default -> List.of();
        };
    }

    /**
     * Checks one text.
     *
     * @param node     the id of the node
     * @param slot     its place
     * @param words    what is written there, by language
     * @param findings gets the problems
     */
    private static void check(@NotNull final String node, @NotNull final TextSlot slot,
                              @NotNull final Map<String, String> words, @NotNull final Findings findings) {
        if (words.values().stream().allMatch(String::isBlank)) {
            findings.warning("text-empty", node, new Words(
                    "Nobody has written what is said here yet. Write the text, or delete what has none.",
                    "Hier hat noch niemand geschrieben, was gesagt wird. Schreibe den Text oder lösche, was keinen "
                            + "hat.",
                    "ここで話す内容がまだ書かれていません。テキストを書くか、テキストのないものを削除してください。"));
            return;
        }
        final int max = slot.maxLength().orElse(TextSlot.MAX_TEXT_LENGTH);
        for (final Map.Entry<String, String> text : new TreeMap<>(words).entrySet()) {
            if (text.getValue().length() > max) {
                final int length = text.getValue().length();
                findings.error("text-too-long", node, new Words(
                        "The text in " + text.getKey() + " has " + length + " characters, and only " + max + " fit "
                                + "here. Shorten it.",
                        "Der Text in " + text.getKey() + " hat " + length + " Zeichen, und nur " + max + " passen hier "
                                + "hinein. Kürze ihn.",
                        text.getKey() + " のテキストは" + length + "文字ですが、ここに入るのは" + max
                                + "文字までです。短くしてください。"));
            }
        }
    }
}
