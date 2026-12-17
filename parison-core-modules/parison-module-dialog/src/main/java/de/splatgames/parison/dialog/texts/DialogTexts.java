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

package de.splatgames.parison.dialog.texts;

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.translation.api.owned.DocumentTexts;
import de.splatgames.parison.translation.api.owned.OwnedSlot;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * Says which texts a conversation has: a line's under {@code n.<node>}, an answer's under {@code n.<node>.a.<answer>}
 * and those of another module's node under {@code n.<node>.x.<name>}.
 *
 * <p>The ids never change, so a text stays with its line through every move, and a deleted line's row is set aside
 * and in use again once the line is back. Every node of the conversation counts, also one inside a node nobody can
 * read and one without a place, since all of them are shown and played again once they have a place. What cannot be
 * judged now is kept as it is: the texts of another module's node that no switched-on module reads, and every text of
 * a kind of node this version does not know. Translators read the texts in the order of the outline, then those of the
 * other nodes in the order they are stored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogTexts {

    /**
     * Not instantiable.
     */
    private DialogTexts() {
    }

    /**
     * Returns the texts of a conversation.
     *
     * @param dialog the conversation
     * @param kinds  the kinds of nodes the switched-on modules add
     * @return its texts in reading order, each once
     */
    @NotNull
    public static DocumentTexts of(@NotNull final DialogDocument dialog, @NotNull final KnownNodes kinds) {
        final Outline outline = Outline.of(dialog, kinds);
        final List<DialogNode> order = new ArrayList<>(dialog.nodes().size());
        outline.order().forEach(node -> order.add(node.node()));
        order.addAll(outline.held());
        order.addAll(outline.astray());
        final Map<String, Participant> cast = dialog.cast().stream()
                .collect(Collectors.toMap(Participant::id, Function.identity(), (first, second) -> first));
        final Set<String> named = new HashSet<>();
        final DocumentTexts.Builder texts = DocumentTexts.builder();
        for (final DialogNode node : order) {
            add(node, dialog.note(), cast, kinds, named, texts);
        }
        return texts.build();
    }

    /**
     * Adds the texts of one node.
     *
     * @param node  the node
     * @param note  where and when the conversation happens
     * @param cast  who takes part, by their ids in the conversation
     * @param kinds the kinds of nodes the switched-on modules add
     * @param named the names already given, so that an answer id that is there twice is named once
     * @param texts gets the texts
     */
    private static void add(@NotNull final DialogNode node, @NotNull final Optional<String> note,
                            @NotNull final Map<String, Participant> cast, @NotNull final KnownNodes kinds,
                            @NotNull final Set<String> named, @NotNull final DocumentTexts.Builder texts) {
        final String line = TextNames.ofLine(node.id());
        switch (node.body()) {
            case NodeBody.Said(var said) -> {
                OwnedSlot slot = about(OwnedSlot.of(line), note);
                final Optional<Participant> speaker = said.speaker().map(cast::get);
                if (speaker.isPresent() && speaker.get().character().isPresent()) {
                    slot = slot.speaker(speaker.get().character().get().character());
                }
                once(slot, named, texts);
            }
            case NodeBody.Asked(var choice) -> choice.answers().forEach(answer ->
                    once(about(OwnedSlot.of(TextNames.ofAnswer(node.id(), answer.id())), note), named, texts));
            case NodeBody.Added(var payload) -> {
                final String start = TextNames.ofAdded(node.id(), "");
                texts.within(start, own -> kinds.read(payload).ifPresentOrElse(
                        meaning -> meaning.texts().forEach(text -> once(added(node, text, note), named, own)),
                        () -> own.keep(start)));
            }
            case NodeBody.Unknown ignored -> {
                // A later version's kind may say something under the node's own name or below it: neither can be
                // judged. Naming the line's text keeps a row that is there in use and adds none.
                once(OwnedSlot.of(line), named, texts);
                texts.keep(line + ".");
            }
            default -> {
                // Blocks, jumps, calls and ends say nothing.
            }
        }
    }

    /**
     * Returns the slot of a text another module's node has.
     *
     * @param node the node
     * @param text the text as the module names it
     * @param note where and when the conversation happens
     * @return the slot, with the module's context or else the note, and its limit
     */
    @NotNull
    private static OwnedSlot added(@NotNull final DialogNode node, @NotNull final TextSlot text,
                                   @NotNull final Optional<String> note) {
        OwnedSlot slot = OwnedSlot.of(TextNames.ofAdded(node.id(), text.name()));
        slot = text.context().isPresent() ? slot.context(text.context().get()) : about(slot, note);
        return text.maxLength().isPresent() ? slot.maxLength(text.maxLength().getAsInt()) : slot;
    }

    /**
     * Returns a slot with the note of the conversation.
     *
     * @param slot the slot
     * @param note where and when the conversation happens
     * @return the slot with the note as its context, or as it is without one
     */
    @NotNull
    private static OwnedSlot about(@NotNull final OwnedSlot slot, @NotNull final Optional<String> note) {
        return note.filter(text -> !text.isBlank()).map(slot::context).orElse(slot);
    }

    /**
     * Adds a slot unless its name was given before.
     *
     * @param slot  the slot
     * @param named the names already given
     * @param texts gets the slot
     */
    private static void once(@NotNull final OwnedSlot slot, @NotNull final Set<String> named,
                             @NotNull final DocumentTexts.Builder texts) {
        if (named.add(slot.name())) {
            texts.slot(slot);
        }
    }
}
