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

import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.document.DialogData;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.text.TreeText;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes a conversation as open JSON, {@code parison.dialog} version 1, for a game to read.
 *
 * <p>The file holds the stored conversation under {@code dialog}, its nodes in the order people read them, then the
 * nodes without a place sorted by id, whose ids {@code aside} lists. Each node carries its words: a line under {@code
 * text}, each answer under its own {@code text}, the texts of a node another module added under {@code texts} by their
 * full names; every text maps language tags to words. A text nobody has written is listed in {@code untold} by node and
 * place, never left out silently, and a text whose node is gone stays under {@code loose}. The fields of every object
 * are sorted, so the same conversation always gives the same bytes, whatever order its nodes were stored or loaded in.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogJsonFormat implements DocumentFormat<Dialog> {

    /**
     * The marker of the file, its {@code format} field.
     */
    @NotNull
    public static final String MARKER = "parison.dialog";

    /**
     * The version of the file's shape, its {@code formatVersion} field.
     */
    public static final int FORMAT_VERSION = 1;

    /**
     * The fields that come first in every object, in this order; the others follow by name.
     */
    @NotNull
    private static final List<String> FIRST = List.of("format", "formatVersion", "dataVersion", "name", "key", "id",
            "kind");

    /**
     * Orders the fields of an object.
     */
    @NotNull
    private static final Comparator<String> FIELDS = Comparator.<String>comparingInt(field -> {
        final int index = FIRST.indexOf(field);
        return index < 0 ? FIRST.size() : index;
    }).thenComparing(Comparator.naturalOrder());

    /**
     * Creates the format.
     */
    public DialogJsonFormat() {
        // Nothing to set up.
    }

    /**
     * Returns the format's name in export requests.
     *
     * @return the name
     */
    @NotNull
    @Override
    public String name() {
        return "json";
    }

    /**
     * Returns the format's name as people see it, in English.
     *
     * @return the name
     */
    @NotNull
    @Override
    public String displayName() {
        return "Open JSON";
    }

    /**
     * Returns the format's name in the other languages Parison speaks.
     *
     * @return the names by language tag
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "Offenes JSON", "ja", "オープンJSON");
    }

    /**
     * Returns what the format is for, in English.
     *
     * @return the description
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("The whole conversation with its words in every language, for your game to read.");
    }

    /**
     * Returns what the format is for, in the other languages Parison speaks.
     *
     * @return the descriptions by language tag
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of("de", "Das ganze Gespräch mit seinen Worten in jeder Sprache, zum Einlesen in dein Spiel.",
                "ja", "すべての言語のセリフを含む会話全体。ゲームで読み込むためのものです。");
    }

    /**
     * Refuses, because the words of a conversation are known only inside its project.
     *
     * @param content the conversation
     * @return never
     * @throws FormatRefusedException always
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final Dialog content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes the conversation with its words.
     *
     * @param content the conversation
     * @param context the export's view of the project, which knows the words
     * @return the one file
     * @throws FormatRefusedException if the words cannot be read, so nothing is exported without them
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final Dialog content, @NotNull final FormatContext context) {
        final ExportedDialog exported = ExportedDialog.read(content, context);
        final ObjectNode file = JsonNodeFactory.instance.objectNode();
        file.put("format", MARKER);
        file.put("formatVersion", FORMAT_VERSION);
        file.put("dataVersion", DialogData.CURRENT.getVersion());
        file.put("name", exported.name());
        final ArrayNode languages = file.putArray("languages");
        exported.languages().forEach(languages::add);
        final ObjectNode dialog = (ObjectNode) DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE,
                exported.dialog()).getOrThrow(IllegalStateException::new);
        final Map<String, JsonNode> stored = new TreeMap<>();
        dialog.get("nodes").forEach(node -> stored.put(node.get("id").asString(), node));
        final ArrayNode nodes = dialog.putArray("nodes");
        final ArrayNode untold = file.putArray("untold");
        for (final Outline.Node node : exported.outline().order()) {
            final ObjectNode written = (ObjectNode) stored.get(node.id());
            spoken(written, exported.of(node.id()));
            nodes.add(written);
            untold(untold, exported, node.id(), ExportedDialog.expected(node));
        }
        final ArrayNode aside = file.putArray("aside");
        for (final DialogNode node : exported.aside()) {
            final ObjectNode written = (ObjectNode) stored.get(node.id());
            spoken(written, exported.of(node.id()));
            nodes.add(written);
            aside.add(node.id());
            untold(untold, exported, node.id(), exported.expected(node));
        }
        final SortedMap<String, SortedMap<String, String>> loose = new TreeMap<>(exported.texts());
        stored.keySet().forEach(id -> loose.keySet().removeAll(exported.of(id).keySet()));
        if (!loose.isEmpty()) {
            final ObjectNode kept = file.putObject("loose");
            loose.forEach((slot, words) -> kept.set(slot, words(words)));
        }
        file.set("dialog", dialog);
        return FileSet.builder().text("dialog.json", TreeText.json(sorted(file))).build();
    }

    /**
     * Lists the texts of a node that nobody has written.
     *
     * @param untold   the list
     * @param exported the conversation with its texts
     * @param node     the id of the node
     * @param expected the places of the texts the node should have
     */
    private static void untold(@NotNull final ArrayNode untold, @NotNull final ExportedDialog exported,
                               @NotNull final String node, @NotNull final List<String> expected) {
        for (final String slot : expected) {
            if (!exported.texts().containsKey(slot)
                    || exported.texts().get(slot).values().stream().allMatch(String::isBlank)) {
                untold.addObject().put("node", node).put("text", slot);
            }
        }
    }

    /**
     * Gives a written node its words.
     *
     * @param node  the node as written
     * @param texts its texts by place, then by language tag
     */
    private static void spoken(@NotNull final ObjectNode node,
                               @NotNull final SortedMap<String, SortedMap<String, String>> texts) {
        final String id = node.get("id").asString();
        final Map<String, ObjectNode> answers = new TreeMap<>();
        final JsonNode choice = node.path("choice").path("answers");
        choice.forEach(answer -> answers.put(TextNames.ofAnswer(id, answer.path("id").asString()),
                (ObjectNode) answer));
        final List<String> rest = new ArrayList<>();
        texts.forEach((slot, words) -> {
            if (slot.equals(TextNames.ofLine(id))) {
                node.set("text", words(words));
            } else if (answers.containsKey(slot)) {
                answers.get(slot).set("text", words(words));
            } else {
                rest.add(slot);
            }
        });
        if (!rest.isEmpty()) {
            final ObjectNode named = node.putObject("texts");
            rest.forEach(slot -> named.set(slot, words(texts.get(slot))));
        }
    }

    /**
     * Writes the words of one text.
     *
     * @param words the words by language tag
     * @return the object of them
     */
    @NotNull
    private static ObjectNode words(@NotNull final Map<String, String> words) {
        final ObjectNode written = JsonNodeFactory.instance.objectNode();
        words.forEach(written::put);
        return written;
    }

    /**
     * Copies a tree with the fields of every object in a fixed order.
     *
     * @param tree the tree
     * @return the sorted copy
     */
    @NotNull
    private static JsonNode sorted(@NotNull final JsonNode tree) {
        if (tree.isObject()) {
            final ObjectNode copy = JsonNodeFactory.instance.objectNode();
            tree.propertyNames().stream().sorted(FIELDS).forEach(field -> copy.set(field, sorted(tree.get(field))));
            return copy;
        }
        if (tree.isArray()) {
            final ArrayNode copy = JsonNodeFactory.instance.arrayNode();
            tree.forEach(each -> copy.add(sorted(each)));
            return copy;
        }
        return tree;
    }

    /**
     * Returns the shape of what the format writes.
     *
     * @return the shape
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file("dialog.json");
    }
}
