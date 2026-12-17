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
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.translation.api.TranslationApi;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A conversation as both exports see it: its nodes in the order people read them, the nodes without a place sorted by
 * id, and every text it owns in Translation, sorted by place and language.
 *
 * <p>Nothing depends on the order in which the nodes are stored beyond the order inside each way, so the same
 * conversation always gives the same files. Instances are immutable and thread-safe.
 *
 * @param name    the name of the document, as people see it in the project
 * @param dialog  the conversation
 * @param outline its nodes as they lie in each other
 * @param aside   the nodes that are inside a step nobody can read or have no place, sorted by id
 * @param texts   the words of every text the conversation owns, by place and then by language tag
 * @param known   the kinds of nodes other modules add, as far as they are known
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ExportedDialog(@NotNull String name,
                      @NotNull DialogDocument dialog,
                      @NotNull Outline outline,
                      @NotNull @Unmodifiable List<DialogNode> aside,
                      @NotNull @Unmodifiable SortedMap<String, SortedMap<String, String>> texts,
                      @NotNull KnownNodes known) {

    /**
     * Reads a conversation that is being exported, with its texts.
     *
     * @param content the conversation
     * @param context the export's view of the project
     * @return the conversation as the exports see it
     * @throws FormatRefusedException if its texts cannot be read, so the export would lose them, if some of them are
     *                                kept in a table the person cannot read, if a text is kept in two rows, or if the
     *                                conversation cannot be told apart from another
     */
    @NotNull
    static ExportedDialog read(@NotNull final Dialog content, @NotNull final FormatContext context) {
        final DialogDocument dialog = DialogDocuments.of(content);
        final List<ProjectDocument<Dialog>> same = context.project().documents(DialogApi.TYPE).stream()
                .filter(document -> document.content().equals(dialog))
                .sorted(Comparator.comparing(ProjectDocument::id)).toList();
        if (same.isEmpty()) {
            throw refused("This conversation is not in the project, so its texts cannot be read and it is not "
                            + "exported.",
                    "Dieses Gespräch ist nicht im Projekt, darum sind seine Texte nicht lesbar und es wird nicht "
                            + "exportiert.",
                    "この会話はプロジェクトにないため、テキストを読めず、書き出しません。");
        }
        if (same.size() > 1 && dialog.key().isBlank()) {
            throw refused("Two conversations are exactly alike, so it is not clear whose texts to export. Give one of "
                            + "them a key, so each export gets its own texts.",
                    "Zwei Gespräche gleichen sich genau, darum ist unklar, wessen Texte exportiert werden. Gib einem "
                            + "einen Schlüssel, damit jeder Export seine eigenen Texte bekommt.",
                    "2つの会話がまったく同じため、どちらのテキストを書き出すか分かりません。各書き出しが自分の"
                            + "テキストを持てるよう、一方にキーを付けてください。");
        }
        if (same.size() > 1) {
            throw refused("Two conversations have the key \"" + dialog.key() + "\". Give one of them another key, so "
                            + "each export gets its own texts.",
                    "Zwei Gespräche haben den Schlüssel „" + dialog.key() + "“. Gib einem einen anderen, damit jeder "
                            + "Export seine eigenen Texte bekommt.",
                    "2つの会話がキー「" + dialog.key() + "」を持っています。各書き出しが自分のテキストを持てるよう、"
                            + "一方のキーを変えてください。");
        }
        final Map<String, Map<String, String>> owned = context.services().find(TranslationApi.STRINGS)
                .flatMap(strings -> strings.owned(DocumentRef.of(same.getFirst().id())))
                .orElseThrow(() -> refused("The texts of this conversation cannot be read, because the Translation "
                                + "module does not answer. Nothing was exported, so no text is lost.",
                        "Die Texte dieses Gesprächs sind nicht lesbar, weil das Übersetzungsmodul nicht antwortet. "
                                + "Nichts wurde exportiert, also geht kein Text verloren.",
                        "翻訳モジュールが応答しないため、この会話のテキストを読めません。何も書き出していないので、"
                                + "テキストは失われていません。"));
        if (context.services().find(TranslationApi.STRINGS)
                .flatMap(strings -> strings.ownedHeld(DocumentRef.of(same.getFirst().id())))
                .filter(HeldElsewhere.HIDDEN::equals).isPresent()) {
            throw refused("Some texts of this conversation are in a translation table you cannot open, so nothing "
                            + "was exported. Ask somebody who can open every table.",
                    "Einige Texte dieses Gesprächs stehen in einer Übersetzungstabelle, die du nicht öffnen kannst, "
                            + "darum wurde nichts exportiert. Bitte jemanden, der jede Tabelle öffnen kann.",
                    "この会話の一部のテキストは、あなたが開けない翻訳表にあるため、何も書き出しませんでした。"
                            + "すべての表を開ける人に頼んでください。");
        }
        final SortedSet<String> twice = new TreeSet<>(context.services().find(TranslationApi.STRINGS)
                .flatMap(strings -> strings.ownedTwice(DocumentRef.of(same.getFirst().id()))).orElse(Set.of()));
        if (!twice.isEmpty()) {
            final String node = nodeOf(twice.first());
            throw refused("The text of step \"" + node + "\" is kept in two rows of the translation tables, so the "
                            + "export cannot tell which one counts and exports nothing. Delete one of the rows.",
                    "Der Text von Schritt „" + node + "“ steht in zwei Zeilen der Übersetzungstabellen, darum ist "
                            + "unklar, welche gilt, und es wird nichts exportiert. Lösche eine der Zeilen.",
                    "ステップ「" + node + "」のテキストが翻訳表の2つの行にあるため、どちらが正しいか分からず、"
                            + "何も書き出しません。どちらかの行を削除してください。");
        }
        final SortedMap<String, SortedMap<String, String>> texts = new TreeMap<>();
        owned.forEach((slot, words) -> texts.put(slot, new TreeMap<>(words)));
        final KnownNodes known = KnownNodes.of(context.extensions());
        final Outline outline = Outline.of(dialog, known);
        final List<DialogNode> aside = new ArrayList<>(outline.held());
        aside.addAll(outline.astray());
        aside.sort(Comparator.comparing(DialogNode::id));
        return new ExportedDialog(same.getFirst().name(), dialog, outline, List.copyOf(aside), texts, known);
    }

    /**
     * Returns the id of the node a text belongs to.
     *
     * @param slot the place of the text, such as {@code n.ask.a.yes}
     * @return the id of its node, such as {@code ask}
     */
    @NotNull
    private static String nodeOf(@NotNull final String slot) {
        final String rest = slot.startsWith(TextNames.ofLine("")) ? slot.substring(TextNames.ofLine("").length())
                : slot;
        final int end = rest.indexOf('.');
        return end < 0 ? rest : rest.substring(0, end);
    }

    /**
     * Returns the places of the texts a node should have, as the checks see them.
     *
     * @param node the node
     * @return the names of its texts
     */
    @NotNull
    @Unmodifiable
    static List<String> expected(@NotNull final Outline.Node node) {
        return expected(node.id(), node.node().body(), node.meaning());
    }

    /**
     * Returns the places of the texts a node set aside should have, as the checks see them.
     *
     * @param node one of {@link #aside()}
     * @return the names of its texts
     */
    @NotNull
    @Unmodifiable
    List<String> expected(@NotNull final DialogNode node) {
        return expected(node.id(), node.body(), node.body() instanceof NodeBody.Added(var payload)
                ? this.known.read(payload) : Optional.empty());
    }

    /**
     * Returns the places of the texts of a node.
     *
     * @param id      the id of the node
     * @param body    what it is
     * @param meaning what it does, for a node of another module that is known
     * @return the names of its texts
     */
    @NotNull
    @Unmodifiable
    private static List<String> expected(@NotNull final String id, @NotNull final NodeBody body,
                                         @NotNull final Optional<KnownNodes.Meaning> meaning) {
        return switch (body) {
            case NodeBody.Said ignored -> List.of(TextNames.ofLine(id));
            case NodeBody.Asked(var choice) -> choice.answers().stream().map(Answer::id)
                    .map(answer -> TextNames.ofAnswer(id, answer)).toList();
            case NodeBody.Added ignored -> meaning.map(each -> each.texts().stream().map(TextSlot::name)
                    .map(name -> TextNames.ofAdded(id, name)).toList()).orElse(List.of());
            default -> List.of();
        };
    }

    /**
     * Returns the texts of one node: the place of its line, of its answers and of what another module added.
     *
     * @param node the id of the node
     * @return the words by place, then by language tag
     */
    @NotNull
    SortedMap<String, SortedMap<String, String>> of(@NotNull final String node) {
        final String line = TextNames.ofLine(node);
        final SortedMap<String, SortedMap<String, String>> found = new TreeMap<>();
        this.texts.subMap(line, line + '/').forEach((slot, words) -> {
            if (slot.equals(line) || slot.startsWith(line + '.')) {
                found.put(slot, words);
            }
        });
        return found;
    }

    /**
     * Returns the languages that have at least one text in the conversation.
     *
     * @return the language tags, sorted
     */
    @NotNull
    SortedSet<String> languages() {
        final SortedSet<String> languages = new TreeSet<>();
        this.texts.values().forEach(words -> words.forEach((language, text) -> {
            if (!text.isBlank()) {
                languages.add(language);
            }
        }));
        return languages;
    }

    /**
     * Makes the exception of a refusal in the three languages of the module.
     *
     * @param english  the reason in English
     * @param german   the reason in German
     * @param japanese the reason in Japanese
     * @return the exception
     */
    @NotNull
    static FormatRefusedException refused(@NotNull final String english, @NotNull final String german,
                                          @NotNull final String japanese) {
        return new FormatRefusedException(FormatRefusal.of(english, Map.of("de", german, "ja", japanese)));
    }
}
