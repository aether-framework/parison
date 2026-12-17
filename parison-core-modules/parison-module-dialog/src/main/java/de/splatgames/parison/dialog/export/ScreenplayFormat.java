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

import de.splatgames.parison.dialog.api.Outcome;
import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * Writes a conversation as a screenplay in Markdown, one file per language, for people to read through or record.
 *
 * <p>The lines stand in reading order; what lies inside an answer or a condition is quoted one level deeper. A text not
 * written in the file's language says so in its place instead of disappearing. The steps without a place and every text
 * no step shows, such as those of steps that are gone, follow at the end. The words around the lines are in the file's
 * language where Parison speaks it, English otherwise. A conversation without any written text gives one English file.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScreenplayFormat implements DocumentFormat<Dialog> {

    /**
     * The start of a line that Markdown reads as a block: a list mark, a numbered item, a heading underline, a rule or
     * a fence. The first group is what stays before the escaped mark, the second the mark.
     */
    @NotNull
    private static final Pattern BLOCK = Pattern.compile("(?m)^([ \\t]*(?:\\d+(?=[.)]))?)([-+=~.)])");

    /**
     * Creates the format.
     */
    public ScreenplayFormat() {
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
        return "screenplay";
    }

    /**
     * Returns the format's name as people see it, in English.
     *
     * @return the name
     */
    @NotNull
    @Override
    public String displayName() {
        return "Screenplay (Markdown)";
    }

    /**
     * Returns the format's name in the other languages Parison speaks.
     *
     * @return the names by language tag
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "Drehbuch (Markdown)", "ja", "台本（Markdown）");
    }

    /**
     * Returns what the format is for, in English.
     *
     * @return the description
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("The conversation to read through or record, one file per language.");
    }

    /**
     * Returns what the format is for, in the other languages Parison speaks.
     *
     * @return the descriptions by language tag
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of("de", "Das Gespräch zum Durchlesen oder Einsprechen, eine Datei pro Sprache.",
                "ja", "通読や収録のための会話。言語ごとに1ファイル。");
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
     * Writes the screenplay in every language that has words.
     *
     * @param content the conversation
     * @param context the export's view of the project, which knows the words and the characters
     * @return one file per language
     * @throws FormatRefusedException if the words cannot be read
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final Dialog content, @NotNull final FormatContext context) {
        final ExportedDialog exported = ExportedDialog.read(content, context);
        final List<String> languages = exported.languages().isEmpty() ? List.of("en")
                : List.copyOf(exported.languages());
        final FileSet.Builder files = FileSet.builder();
        languages.forEach(language -> files.text(language + ".md", new Page(exported, context, language).write()));
        return files.build();
    }

    /**
     * Returns the shape of what the format writes.
     *
     * @return the shape
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.directory();
    }

    /**
     * One screenplay being written in one language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Page {

        /**
         * The conversation and its words.
         */
        @NotNull
        private final ExportedDialog exported;

        /**
         * The export's view of the project.
         */
        @NotNull
        private final FormatContext context;

        /**
         * The language tag of the file.
         */
        @NotNull
        private final String language;

        /**
         * The words around the lines.
         */
        @NotNull
        private final ScreenplayWords words;

        /**
         * The text so far.
         */
        @NotNull
        private final StringBuilder out = new StringBuilder();

        /**
         * How deep the last paragraph was quoted, or {@code -1} after a heading or a rule: the empty line between two
         * paragraphs stays inside the quote they share.
         */
        private int open = -1;

        /**
         * The names of the texts already on the page; every other text is listed at the end, so none is left out.
         */
        @NotNull
        private final Set<String> shown = new HashSet<>();

        /**
         * Starts a page.
         *
         * @param exported the conversation and its words
         * @param context  the export's view of the project
         * @param language the language tag of the file
         */
        private Page(@NotNull final ExportedDialog exported, @NotNull final FormatContext context,
                     @NotNull final String language) {
            this.exported = exported;
            this.context = context;
            this.language = language;
            this.words = ScreenplayWords.in(language);
        }

        /**
         * Writes the whole page.
         *
         * @return the Markdown
         */
        @NotNull
        private String write() {
            this.out.append("# ").append(escaped(this.exported.name())).append("\n\n");
            this.exported.dialog().note().ifPresent(note -> this.block(0, "*" + escaped(note) + "*"));
            if (!this.exported.dialog().cast().isEmpty()) {
                this.block(0, "**" + this.words.cast() + ":** " + this.exported.dialog().cast().stream()
                        .map(this::named).collect(Collectors.joining(", ")));
            }
            this.close();
            this.out.append("---\n\n");
            Optional<Outline.Node> next = this.exported.outline().first();
            while (next.isPresent() && next.get().node().in().isEmpty()) {
                this.step(next.get(), 0, true);
                next = next.get().after();
            }
            if (!this.exported.aside().isEmpty()) {
                this.close();
                this.out.append("## ").append(this.words.aside()).append("\n\n");
                this.exported.aside().forEach(node -> this.step(node, 0));
            }
            final List<String> loose = new ArrayList<>(this.exported.texts().keySet());
            loose.removeAll(this.shown);
            Collections.sort(loose);
            if (!loose.isEmpty()) {
                this.close();
                this.out.append("## ").append(this.words.loose()).append("\n\n");
                loose.forEach(slot -> this.block(0, "`" + slot + "`: " + this.text(slot)));
            }
            return this.out.toString().stripTrailing() + "\n";
        }

        /**
         * Writes one placed step and, if asked, what lies inside it.
         *
         * @param node   the step
         * @param depth  how deep it is quoted
         * @param inside whether what lies inside it is written too
         */
        private void step(@NotNull final Outline.Node node, final int depth, final boolean inside) {
            this.step(node.node(), depth);
            if (!inside) {
                return;
            }
            final String id = node.id();
            switch (node.node().body()) {
                case NodeBody.Asked(var choice) -> choice.answers().forEach(answer -> {
                    this.block(depth, "- " + this.text(TextNames.ofAnswer(id, answer.id())) + this.tags(answer));
                    this.way(node, answer.id(), depth + 1);
                });
                case NodeBody.IfBlock ignored -> {
                    this.block(depth, "*" + this.words.when() + ":*");
                    this.way(node, Within.THEN, depth + 1);
                    this.block(depth, "*" + this.words.otherwise() + ":*");
                    this.way(node, Within.OTHERWISE, depth + 1);
                }
                case NodeBody.Added ignored when node.meaning().isPresent() -> {
                    for (final Outcome outcome : node.meaning().get().outcomes()) {
                        this.block(depth, "- *" + escaped(outcome.title().map(title -> title.in(this.language))
                                .orElse(outcome.id())) + "*" + (Condition.ALWAYS.equals(outcome.when()) ? ""
                                : " (" + this.words.onlyIf() + ")"));
                        this.way(node, outcome.id(), depth + 1);
                    }
                }
                default -> {
                    // Nothing lies inside.
                }
            }
        }

        /**
         * Writes the steps of one way of a step.
         *
         * @param around the step the way belongs to
         * @param way    the way's id
         * @param depth  how deep its steps are quoted
         */
        private void way(@NotNull final Outline.Node around, @NotNull final String way, final int depth) {
            Optional<Outline.Node> next = around.into(way);
            while (next.isPresent() && next.get().node().in()
                    .filter(in -> in.node().equals(around.id()) && in.outcome().equals(way)).isPresent()) {
                this.step(next.get(), depth, true);
                next = next.get().after();
            }
        }

        /**
         * Writes the block of one step itself, without what lies inside it.
         *
         * @param node  the step
         * @param depth how deep it is quoted
         */
        private void step(@NotNull final DialogNode node, final int depth) {
            final String id = node.id();
            switch (node.body()) {
                case NodeBody.Said(var line) -> this.block(depth, "**" + line.speaker()
                        .flatMap(speaker -> this.exported.dialog().cast().stream()
                                .filter(each -> each.id().equals(speaker)).findFirst())
                        .map(this::named).orElse(this.words.nobody()).toUpperCase(Locale.ROOT) + ":** "
                        + this.text(TextNames.ofLine(id)));
                case NodeBody.Asked ignored -> this.block(depth, "**" + this.words.chooses() + ":**");
                case NodeBody.IfBlock ignored -> {
                    // Its two ways say what it is.
                }
                case NodeBody.Changes(var effects) -> this.block(depth,
                        "*(" + this.words.remembering(effects.size()) + ")*");
                case NodeBody.Jump(var target) -> this.block(depth, "*" + this.words.goesOn()
                        .formatted(this.words.quoted(this.excerpt(target))) + "*");
                case NodeBody.Calls ignored -> this.block(depth, "*" + this.words.scene() + "*");
                case NodeBody.Added(var payload) -> {
                    this.block(depth, "**" + escaped(KnownNodes.of(this.context.extensions()).all()
                            .stream().filter(kind -> kind.type().equals(payload.type())).findFirst()
                            .map(kind -> kind.title().in(this.language)).orElse(payload.type().id())) + "**");
                    this.exported.of(id).forEach((slot, ignored) -> this.block(depth, this.text(slot)));
                }
                case NodeBody.End ignored -> this.block(depth, "*" + this.words.end() + "*");
                case NodeBody.Unknown ignored -> this.block(depth, "*" + this.words.unknown() + "*");
            }
        }

        /**
         * Returns the tags of an answer.
         *
         * @param answer the answer
         * @return its tags, each in brackets, or nothing
         */
        @NotNull
        private String tags(@NotNull final Answer answer) {
            final List<String> tags = new ArrayList<>();
            if (!Condition.ALWAYS.equals(answer.when())) {
                tags.add(this.words.onlyIf());
            }
            if (answer.once()) {
                tags.add(this.words.once());
            }
            if (!answer.effects().isEmpty()) {
                tags.add(this.words.remembering(answer.effects().size()));
            }
            return tags.isEmpty() ? "" : " (" + String.join(", ", tags) + ")";
        }

        /**
         * Returns how the step a jump goes to is called: its name, else the beginning of its line, else its id.
         *
         * @param target the id of the step
         * @return what to call it
         */
        @NotNull
        private String excerpt(@NotNull final String target) {
            final Optional<DialogNode> node = this.exported.dialog().nodes().stream()
                    .filter(each -> each.id().equals(target)).findFirst();
            final Optional<String> said = Optional.ofNullable(this.exported.texts().get(TextNames.ofLine(target)))
                    .map(texts -> texts.get(this.language)).filter(text -> !text.isBlank())
                    .map(String::strip).map(text -> text.codePointCount(0, text.length()) > 40
                            ? text.substring(0, text.offsetByCodePoints(0, 40)).strip() + "…" : text);
            return escaped(node.flatMap(DialogNode::name).or(() -> said).orElse(target));
        }

        /**
         * Returns how a participant is named.
         *
         * @param participant the participant
         * @return the player label, the character's document name, the extra's name, or the unknown label
         */
        @NotNull
        private String named(@NotNull final Participant participant) {
            if (participant.isPlayer()) {
                return this.words.player();
            }
            return escaped(participant.character().flatMap(character -> this.context.project()
                            .documents(NpcApi.CHARACTER).stream()
                            .filter(document -> document.id().equals(character.target())).findFirst()
                            .map(document -> document.name()))
                    .or(participant::extra).orElse(this.words.nobody()));
        }

        /**
         * Returns a text in the file's language, or a note in its place that it is not written yet.
         *
         * @param slot the place of the text
         * @return the escaped text or the note
         */
        @NotNull
        private String text(@NotNull final String slot) {
            this.shown.add(slot);
            final SortedMap<String, String> texts = this.exported.texts().get(slot);
            final String text = texts == null ? null : texts.get(this.language);
            if (text != null && !text.isBlank()) {
                return escaped(text.strip());
            }
            final boolean elsewhere = texts != null && texts.values().stream().anyMatch(each -> !each.isBlank());
            return "*(" + (elsewhere ? this.words.untoldIn().formatted(ScreenplayWords.language(this.language,
                    this.language)) : this.words.untold()) + ")*";
        }

        /**
         * Adds a paragraph, quoted to a depth.
         *
         * @param depth how deep it is quoted
         * @param text  the paragraph, possibly over several lines
         */
        private void block(final int depth, @NotNull final String text) {
            if (this.open >= 0) {
                this.out.append("> ".repeat(Math.min(this.open, depth)).stripTrailing()).append('\n');
            }
            final String prefix = "> ".repeat(depth);
            text.lines().forEach(line -> this.out.append((prefix + line).stripTrailing()).append('\n'));
            this.open = depth;
        }

        /**
         * Ends the last paragraph before a heading or a rule.
         */
        private void close() {
            if (this.open >= 0) {
                this.out.append('\n');
            }
            this.open = -1;
        }
    }

    /**
     * Escapes the characters Markdown would read as markup, and the first mark of a line that would begin a heading
     * underline, a list, a rule or a fence.
     *
     * @param text the plain text
     * @return the text as Markdown shows it
     */
    @NotNull
    static String escaped(@NotNull final String text) {
        final StringBuilder escaped = new StringBuilder(text.length());
        text.codePoints().forEach(point -> {
            if ("\\`*_[]#<>|".indexOf(point) >= 0) {
                escaped.append('\\');
            }
            escaped.appendCodePoint(point);
        });
        return BLOCK.matcher(escaped).replaceAll("$1\\\\$2");
    }
}
