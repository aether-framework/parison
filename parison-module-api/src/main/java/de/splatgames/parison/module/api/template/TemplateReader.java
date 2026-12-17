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

package de.splatgames.parison.module.api.template;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.work.ProgressFacet;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.composer.Composer;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;
import org.snakeyaml.engine.v2.parser.ParserImpl;
import org.snakeyaml.engine.v2.scanner.StreamReader;
import org.snakeyaml.engine.v2.schema.CoreSchema;

/**
 * Reads a folder template from YAML and checks it against every rule of the format.
 *
 * <p>The text is composed into YAML nodes, not into Java objects, because every node keeps the line and column it
 * started at; each rule then reports its problem at the node that breaks it. The YAML 1.2 core schema decides what a
 * plain scalar is ({@code 2024} a number, {@code true} a yes-no value, {@code ~} nothing), the schema editors use, so
 * a file an editor accepts the reader accepts too. The reader collects every problem instead of stopping at the
 * first, and builds the template only when there is none.
 *
 * <p>Anchors are refused rather than expanded, which also keeps a small file from expanding into a huge one, and the
 * file's size is checked before it is parsed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TemplateReader {

    /**
     * The fields of the template itself, in the order the messages list them.
     */
    static final List<String> TEMPLATE_FIELDS = List.of("format", "name", "description", "translations",
            "folders");

    /**
     * The fields of a translation of the template.
     */
    static final List<String> TRANSLATION_FIELDS = List.of("name", "description");

    /**
     * The fields of a folder.
     */
    static final List<String> FOLDER_FIELDS = List.of("name", "translations", "modules", "folders");

    /**
     * The source's lines, for excerpts.
     */
    @NotNull
    private final List<String> lines;

    /**
     * The problems found so far.
     */
    @NotNull
    private final List<TemplateProblem> problems = new ArrayList<>();

    /**
     * The nodes already visited, to report an alias once and never walk into it twice.
     */
    @NotNull
    private final Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * How many folders have been read so far.
     */
    private int folderCount;

    /**
     * Creates a reader of one source.
     *
     * @param source the source text
     */
    private TemplateReader(@NotNull final String source) {
        this.lines = lines(source);
    }

    /**
     * Reads a template from its bytes.
     *
     * @param source the bytes, expected in UTF-8
     * @return the outcome
     */
    @NotNull
    static FolderTemplateCheck read(@NotNull final byte[] source) {
        if (source.length > FolderTemplate.MAX_BYTES) {
            return tooLarge(source.length);
        }
        final String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(source)).toString();
        } catch (final CharacterCodingException exception) {
            return new FolderTemplateCheck(null, List.of(new TemplateProblem(1, 1, "", TemplateProblem.Kind.ENCODING,
                    Map.of(), "The file is not UTF-8; save it as UTF-8 and read it again", "")));
        }
        return read(text);
    }

    /**
     * Reads a template from its text.
     *
     * @param source the text
     * @return the outcome
     */
    @NotNull
    static FolderTemplateCheck read(@NotNull final String source) {
        final String text = source.startsWith("﻿") ? source.substring(1) : source;
        final int bytes = utf8Length(text);
        if (bytes > FolderTemplate.MAX_BYTES) {
            return tooLarge(bytes);
        }
        return new TemplateReader(text).check(text);
    }

    /**
     * Reports a file that is too large.
     *
     * @param bytes its size in bytes
     * @return the outcome
     */
    @NotNull
    private static FolderTemplateCheck tooLarge(final int bytes) {
        return new FolderTemplateCheck(null, List.of(new TemplateProblem(1, 1, "", TemplateProblem.Kind.TOO_LARGE,
                Map.of("bytes", Integer.toString(bytes), "max", Integer.toString(FolderTemplate.MAX_BYTES)),
                "The file has " + bytes + " bytes; a template has at most " + FolderTemplate.MAX_BYTES, "")));
    }

    /**
     * Parses the text and checks the template.
     *
     * @param text the text, without a byte order mark
     * @return the outcome
     */
    @NotNull
    private FolderTemplateCheck check(@NotNull final String text) {
        final int[] deep = YamlNesting.beyond(text);
        if (deep != null) {
            final String detail = "it nests more than " + YamlNesting.MAX + " levels deep";
            this.problems.add(new TemplateProblem(deep[0], deep[1], "", TemplateProblem.Kind.SYNTAX,
                    Map.of("detail", detail), "The text is not valid YAML here (" + detail + ")",
                    this.excerpt(deep[0])));
            return this.outcome(null);
        }
        final LoadSettings settings = LoadSettings.builder().setSchema(new CoreSchema()).setUseMarks(true)
                .setCodePointLimit(FolderTemplate.MAX_BYTES + 1).setAllowRecursiveKeys(false)
                .setMaxAliasesForCollections(FolderTemplate.MAX_FOLDERS).build();
        final Optional<Node> root;
        try {
            root = new Composer(settings, new ParserImpl(settings, new StreamReader(settings,
                    new StringReader(text)))).getSingleNode();
        } catch (final MarkedYamlEngineException exception) {
            final Mark mark = exception.getProblemMark().or(exception::getContextMark).orElse(null);
            final String detail = Optional.ofNullable(exception.getProblem()).orElse(exception.getContext());
            this.syntax(mark, detail == null ? "" : detail.strip());
            return this.outcome(null);
        } catch (final YamlEngineException exception) {
            this.syntax(null, String.valueOf(exception.getMessage()).strip());
            return this.outcome(null);
        }
        if (root.isEmpty()) {
            this.problems.add(new TemplateProblem(1, 1, "", TemplateProblem.Kind.EMPTY, Map.of(),
                    "The file holds no template; write at least a name and the folders", ""));
            return this.outcome(null);
        }
        return this.outcome(this.template(root.get()));
    }

    /**
     * Reports a syntax error.
     *
     * @param mark   where the parser stopped, or {@code null}
     * @param detail the parser's description
     */
    private void syntax(@Nullable final Mark mark, @NotNull final String detail) {
        final int line = mark == null ? 1 : mark.getLine() + 1;
        final int column = mark == null ? 1 : mark.getColumn() + 1;
        this.problems.add(new TemplateProblem(line, column, "", TemplateProblem.Kind.SYNTAX, Map.of("detail", detail),
                "The text is not valid YAML here (" + detail + ")", this.excerpt(line)));
    }

    /**
     * Returns the outcome of the check.
     *
     * @param template the template built, or {@code null}
     * @return the template if there are no problems, else the problems in file order
     */
    @NotNull
    private FolderTemplateCheck outcome(@Nullable final FolderTemplate template) {
        if (this.problems.isEmpty() && template != null) {
            return new FolderTemplateCheck(template, List.of());
        }
        final List<TemplateProblem> sorted = new ArrayList<>(this.problems);
        sorted.sort(Comparator.comparingInt(TemplateProblem::line).thenComparingInt(TemplateProblem::column));
        return new FolderTemplateCheck(null, sorted);
    }

    // ------------------------------------------------------------------------------------------------ the template

    /**
     * Checks the template's root.
     *
     * @param root the root node
     * @return the template, or {@code null} if anything is wrong
     */
    @Nullable
    private FolderTemplate template(@NotNull final Node root) {
        final Map<String, NodeTuple> fields = this.mapping(root, "", TEMPLATE_FIELDS);
        if (fields == null) {
            return null;
        }
        final int format = this.format(fields.get("format"));
        final String name = this.requiredText(root, fields, "name", "", FolderTemplate.MAX_NAME_LENGTH);
        final NodeTuple descriptionField = fields.get("description");
        final String description = descriptionField == null ? null : this.text(descriptionField.getValueNode(),
                "/description", LocalizedText.MAX_LENGTH);
        final Map<String, String> names = new TreeMap<>();
        final Map<String, String> descriptions = new TreeMap<>();
        final NodeTuple translations = fields.get("translations");
        if (translations != null) {
            this.templateTranslations(translations.getValueNode(), descriptionField != null, names, descriptions);
        }
        final List<FolderTemplate.Folder> folders = new ArrayList<>();
        final NodeTuple folderField = fields.get("folders");
        if (folderField == null) {
            this.missing(root, "", "folders");
        } else {
            final List<FolderTemplate.Folder> read = this.folders(folderField.getValueNode(), "/folders", 1);
            if (read != null && ((SequenceNode) folderField.getValueNode()).getValue().isEmpty()) {
                this.add(folderField.getValueNode(), "/folders", TemplateProblem.Kind.LIST_EMPTY,
                        Map.of("field", "folders"), "The template has no folders; list at least one under folders");
            }
            if (read != null) {
                folders.addAll(read);
            }
        }
        if (!this.problems.isEmpty() || name == null) {
            return null;
        }
        return new FolderTemplate(format, LocalizedText.of(name, names),
                description == null ? null : LocalizedText.of(description, descriptions), folders);
    }

    /**
     * Checks the format field.
     *
     * @param field the field, or {@code null} if it is absent
     * @return the format
     */
    private int format(@Nullable final NodeTuple field) {
        if (field == null) {
            return FolderTemplate.FORMAT;
        }
        final Node value = field.getValueNode();
        if (!this.expect(value, "/format", "number")) {
            return FolderTemplate.FORMAT;
        }
        final String text = ((ScalarNode) value).getValue();
        if (!text.equals(Integer.toString(FolderTemplate.FORMAT))) {
            this.add(value, "/format", TemplateProblem.Kind.FORMAT_UNSUPPORTED, Map.of("found", text, "supported",
                    Integer.toString(FolderTemplate.FORMAT)), "The format " + text + " is not one this Parison "
                    + "reads; write format: " + FolderTemplate.FORMAT);
        }
        return FolderTemplate.FORMAT;
    }

    /**
     * Checks the template's translations.
     *
     * @param node           the translations node
     * @param hasDescription whether the template has a description to translate
     * @param names          receives the translated names
     * @param descriptions   receives the translated descriptions
     */
    private void templateTranslations(@NotNull final Node node,
                                      final boolean hasDescription,
                                      @NotNull final Map<String, String> names,
                                      @NotNull final Map<String, String> descriptions) {
        final Map<String, NodeTuple> languages = this.languages(node, "/translations");
        if (languages == null) {
            return;
        }
        for (final Map.Entry<String, NodeTuple> language : languages.entrySet()) {
            final String tag = language.getKey();
            final String path = "/translations/" + pointer(tag);
            final Node value = language.getValue().getValueNode();
            final Map<String, NodeTuple> fields = this.mapping(value, path, TRANSLATION_FIELDS);
            if (fields == null) {
                continue;
            }
            if (((MappingNode) value).getValue().isEmpty()) {
                this.add(value, path, TemplateProblem.Kind.TRANSLATION_EMPTY, Map.of(), "The translation " + tag
                        + " holds nothing; give it a name, a description or both");
            }
            final NodeTuple name = fields.get("name");
            if (name != null) {
                final String text = this.text(name.getValueNode(), path + "/name", FolderTemplate.MAX_NAME_LENGTH);
                if (text != null) {
                    names.put(tag, text);
                }
            }
            final NodeTuple description = fields.get("description");
            if (description != null) {
                if (!hasDescription) {
                    this.add(description.getKeyNode(), path + "/description",
                            TemplateProblem.Kind.TRANSLATION_WITHOUT_DEFAULT, Map.of(), "The translation " + tag
                                    + " has a description, but the template has none to translate; add a "
                                    + "description to the template");
                }
                final String text = this.text(description.getValueNode(), path + "/description",
                        LocalizedText.MAX_LENGTH);
                if (text != null) {
                    descriptions.put(tag, text);
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- the folders

    /**
     * Checks a list of folders in one place.
     *
     * @param node  the list node
     * @param path  its pointer
     * @param depth the depth of the folders in it, from 1
     * @return the folders, or {@code null} if the node is no list
     */
    @Nullable
    private List<FolderTemplate.Folder> folders(@NotNull final Node node, @NotNull final String path,
                                                final int depth) {
        if (!this.expect(node, path, "list")) {
            return null;
        }
        final List<Node> items = ((SequenceNode) node).getValue();
        final List<FolderTemplate.Folder> folders = new ArrayList<>();
        final List<Node> nameNodes = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            final Node item = items.get(index);
            final String itemPath = path + "/" + index;
            if (depth > FolderTemplate.MAX_DEPTH) {
                this.add(item, itemPath, TemplateProblem.Kind.TOO_DEEP, Map.of("depth", Integer.toString(depth),
                        "max", Integer.toString(FolderTemplate.MAX_DEPTH)), "This folder is nested " + depth
                        + " levels deep; a template goes at most " + FolderTemplate.MAX_DEPTH + " deep, so an "
                        + "export still works on Windows");
                return folders;
            }
            this.folderCount++;
            if (this.folderCount == FolderTemplate.MAX_FOLDERS + 1) {
                this.add(item, itemPath, TemplateProblem.Kind.TOO_MANY_FOLDERS, Map.of("max",
                        Integer.toString(FolderTemplate.MAX_FOLDERS)), "This is folder number "
                        + this.folderCount + "; a template holds at most " + FolderTemplate.MAX_FOLDERS);
            }
            final Folding folding = this.folder(item, itemPath, depth);
            if (folding != null) {
                folders.add(folding.folder());
                nameNodes.add(folding.nameNode());
            }
        }
        this.requireDistinct(folders, nameNodes, path);
        return folders;
    }

    /**
     * A folder read, with the node of its name for problems about the name.
     *
     * @param folder   the folder
     * @param nameNode the node of its name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Folding(@NotNull FolderTemplate.Folder folder, @NotNull Node nameNode) {
    }

    /**
     * Checks one folder and everything inside it.
     *
     * @param node  the folder node
     * @param path  its pointer
     * @param depth its depth, from 1
     * @return the folder, or {@code null} if its name cannot be read
     */
    @Nullable
    private Folding folder(@NotNull final Node node, @NotNull final String path, final int depth) {
        final Map<String, NodeTuple> fields = this.mapping(node, path, FOLDER_FIELDS);
        if (fields == null) {
            return null;
        }
        final NodeTuple nameField = fields.get("name");
        String name = null;
        if (nameField == null) {
            this.missing(node, path, "name");
        } else {
            name = this.folderName(nameField.getValueNode(), path + "/name");
        }
        final Map<String, String> translations = new TreeMap<>();
        final NodeTuple translationField = fields.get("translations");
        if (translationField != null) {
            final Map<String, NodeTuple> languages = this.languages(translationField.getValueNode(),
                    path + "/translations");
            if (languages != null) {
                languages.forEach((tag, tuple) -> {
                    final String translated = this.folderName(tuple.getValueNode(), path + "/translations/"
                            + pointer(tag));
                    if (translated != null) {
                        translations.put(tag, translated);
                    }
                });
            }
        }
        final List<ModuleId> modules = new ArrayList<>();
        final NodeTuple moduleField = fields.get("modules");
        if (moduleField != null) {
            this.modules(moduleField.getValueNode(), path + "/modules", modules);
        }
        final List<FolderTemplate.Folder> children = new ArrayList<>();
        final NodeTuple childField = fields.get("folders");
        if (childField != null) {
            final List<FolderTemplate.Folder> read = this.folders(childField.getValueNode(), path + "/folders",
                    depth + 1);
            if (read != null) {
                children.addAll(read);
            }
        }
        if (name == null || nameField == null) {
            return null;
        }
        final Mark start = node.getStartMark().orElse(null);
        return new Folding(new FolderTemplate.Folder(LocalizedText.of(name, translations), modules, children,
                start == null ? 1 : start.getLine() + 1, start == null ? 1 : start.getColumn() + 1),
                nameField.getValueNode());
    }

    /**
     * Checks a folder name.
     *
     * @param node the name node
     * @param path its pointer
     * @return the name, or {@code null} if it breaks a rule
     */
    @Nullable
    private String folderName(@NotNull final Node node, @NotNull final String path) {
        final String name = this.text(node, path, FolderTemplate.MAX_FOLDER_NAME_LENGTH);
        if (name == null) {
            return null;
        }
        if (Character.isWhitespace(name.charAt(0)) || Character.isWhitespace(name.charAt(name.length() - 1))) {
            this.add(node, path, TemplateProblem.Kind.NAME_SPACE_AT_END, Map.of(), "The folder name \"" + name
                    + "\" starts or ends with a space; remove it");
            return null;
        }
        for (final char separator : new char[] {'/', '\\'}) {
            if (name.indexOf(separator) >= 0) {
                this.add(node, path, TemplateProblem.Kind.NAME_SEPARATOR, Map.of("character",
                        String.valueOf(separator)), "The folder name \"" + name + "\" contains " + separator
                        + ", which separates folders; write the inner folder under folders instead");
                return null;
            }
        }
        if (name.chars().allMatch(character -> character == '.')) {
            this.add(node, path, TemplateProblem.Kind.NAME_DOTS, Map.of(), "The folder name \"" + name + "\" is "
                    + "made only of dots, which file systems read as the folder itself or its parent");
            return null;
        }
        return name;
    }

    /**
     * Checks the modules of a folder.
     *
     * @param node    the list node
     * @param path    its pointer
     * @param modules receives the valid module ids
     */
    private void modules(@NotNull final Node node, @NotNull final String path, @NotNull final List<ModuleId> modules) {
        if (!this.expect(node, path, "list")) {
            return;
        }
        final List<Node> items = ((SequenceNode) node).getValue();
        if (items.size() > FolderTemplate.MAX_MODULES) {
            this.add(items.get(FolderTemplate.MAX_MODULES), path + "/" + FolderTemplate.MAX_MODULES,
                    TemplateProblem.Kind.TOO_MANY_MODULES, Map.of("max", Integer.toString(FolderTemplate.MAX_MODULES)),
                    "A folder names at most " + FolderTemplate.MAX_MODULES + " modules");
        }
        final Map<String, Node> seen = new LinkedHashMap<>();
        for (int index = 0; index < items.size(); index++) {
            final Node item = items.get(index);
            final String itemPath = path + "/" + index;
            if (!this.expect(item, itemPath, "text")) {
                continue;
            }
            final String id = ((ScalarNode) item).getValue();
            if (!ModuleId.isValid(id)) {
                this.add(item, itemPath, TemplateProblem.Kind.MODULE_ID, Map.of("id", id), "\"" + id + "\" is no "
                        + "module id; a module id looks like core.translation: lower-case words joined by dots");
                continue;
            }
            final Node first = seen.putIfAbsent(id, item);
            if (first != null) {
                this.add(item, itemPath, TemplateProblem.Kind.MODULE_DUPLICATE, Map.of("id", id, "firstLine",
                        Integer.toString(lineOf(first))), "The module " + id + " is named twice; it is already on "
                        + "line " + lineOf(first));
                continue;
            }
            modules.add(ModuleId.of(id));
        }
    }

    /**
     * Checks that the folders of one place have distinct names in every language.
     *
     * @param folders   the folders
     * @param nameNodes the node of each folder's name
     * @param path      the pointer of the list
     */
    private void requireDistinct(@NotNull final List<FolderTemplate.Folder> folders,
                                 @NotNull final List<Node> nameNodes,
                                 @NotNull final String path) {
        final Set<String> languages = new LinkedHashSet<>();
        languages.add("");
        folders.forEach(folder -> languages.addAll(folder.name().translations().keySet()));
        final Set<Integer> reported = new LinkedHashSet<>();
        for (final String language : languages) {
            final Map<String, Integer> keys = new LinkedHashMap<>();
            for (int index = 0; index < folders.size(); index++) {
                final LocalizedText name = folders.get(index).name();
                final String shown = language.isEmpty() ? name.text() : name.in(language);
                final Integer first = keys.putIfAbsent(key(shown), index);
                if (first != null && reported.add(index)) {
                    final Node node = nameNodes.get(index);
                    final int firstLine = folders.get(first).line();
                    this.add(node, path + "/" + index + "/name", TemplateProblem.Kind.NAME_TAKEN, Map.of("name",
                            shown, "firstLine", Integer.toString(firstLine), "language", language), "The name \""
                            + shown + "\" is already taken here" + (language.isEmpty() ? "" : " in " + language)
                            + " by the folder on line " + firstLine + "; names in one place differ in more than "
                            + "case");
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------- the building blocks

    /**
     * Checks that a node is a mapping of known fields, each once.
     *
     * @param node    the node
     * @param path    its pointer
     * @param allowed the known fields
     * @return the fields by name in the order of the file, or {@code null} if the node is no mapping
     */
    @Nullable
    private Map<String, NodeTuple> mapping(@NotNull final Node node,
                                           @NotNull final String path,
                                           @NotNull final List<String> allowed) {
        if (!this.expect(node, path, "mapping")) {
            return null;
        }
        final Map<String, NodeTuple> fields = new LinkedHashMap<>();
        for (final NodeTuple tuple : ((MappingNode) node).getValue()) {
            final Node key = tuple.getKeyNode();
            if (!this.expect(key, path, "text")) {
                continue;
            }
            final String field = ((ScalarNode) key).getValue();
            if (!allowed.contains(field)) {
                final String suggestion = suggest(field, allowed);
                final Map<String, String> arguments = new TreeMap<>();
                arguments.put("field", field);
                arguments.put("allowed", String.join(", ", allowed));
                if (suggestion != null) {
                    arguments.put("suggestion", suggestion);
                }
                this.add(key, path + "/" + pointer(field), TemplateProblem.Kind.UNKNOWN_FIELD, arguments,
                        "The field " + field + " is not part of the format" + (suggestion == null ? "; the fields "
                                + "here are " + String.join(", ", allowed) : "; did you mean " + suggestion + "?"));
                continue;
            }
            final NodeTuple first = fields.putIfAbsent(field, tuple);
            if (first != null) {
                this.duplicate(key, path + "/" + pointer(field), field, first.getKeyNode());
            }
        }
        return fields;
    }

    /**
     * Checks that a node is a mapping of language tags, each once.
     *
     * @param node the node
     * @param path its pointer
     * @return the entries by tag in the order of the file, or {@code null} if the node is no mapping
     */
    @Nullable
    private Map<String, NodeTuple> languages(@NotNull final Node node, @NotNull final String path) {
        if (!this.expect(node, path, "mapping")) {
            return null;
        }
        final Map<String, NodeTuple> languages = new LinkedHashMap<>();
        final Map<String, NodeTuple> folded = new LinkedHashMap<>();
        for (final NodeTuple tuple : ((MappingNode) node).getValue()) {
            final Node key = tuple.getKeyNode();
            if (!this.expect(key, path, "text")) {
                continue;
            }
            final String tag = ((ScalarNode) key).getValue();
            final String tagPath = path + "/" + pointer(tag);
            if (!ProgressFacet.isLanguageTag(tag)) {
                this.add(key, tagPath, TemplateProblem.Kind.LANGUAGE_TAG, Map.of("tag", tag), "\"" + tag + "\" is no "
                        + "language tag; use a tag such as de, ja or pt-BR");
                continue;
            }
            final NodeTuple first = folded.putIfAbsent(tag.toLowerCase(Locale.ROOT), tuple);
            if (first != null) {
                final String firstTag = ((ScalarNode) first.getKeyNode()).getValue();
                if (firstTag.equals(tag)) {
                    this.duplicate(key, tagPath, tag, first.getKeyNode());
                } else {
                    this.add(key, tagPath, TemplateProblem.Kind.LANGUAGE_DUPLICATE, Map.of("tag", tag, "first",
                            firstTag), "The translations " + firstTag + " and " + tag + " are for the same "
                            + "language; keep one");
                }
                continue;
            }
            languages.put(tag, tuple);
        }
        return languages;
    }

    /**
     * Reads a required text field.
     *
     * @param owner     the mapping node, for a missing field
     * @param fields    the mapping's fields
     * @param field     the field
     * @param path      the mapping's pointer
     * @param maxLength the most characters
     * @return the text, or {@code null} if it is missing or breaks a rule
     */
    @Nullable
    private String requiredText(@NotNull final Node owner,
                                @NotNull final Map<String, NodeTuple> fields,
                                @NotNull final String field,
                                @NotNull final String path,
                                final int maxLength) {
        final NodeTuple tuple = fields.get(field);
        if (tuple == null) {
            this.missing(owner, path, field);
            return null;
        }
        return this.text(tuple.getValueNode(), path + "/" + field, maxLength);
    }

    /**
     * Reads a text: not blank, not too long, without control characters.
     *
     * @param node      the node
     * @param path      its pointer
     * @param maxLength the most characters, in UTF-16 units
     * @return the text, or {@code null} if it breaks a rule
     */
    @Nullable
    private String text(@NotNull final Node node, @NotNull final String path, final int maxLength) {
        if (!this.expect(node, path, "text")) {
            return null;
        }
        final String text = ((ScalarNode) node).getValue();
        if (text.isBlank()) {
            this.add(node, path, TemplateProblem.Kind.TEXT_BLANK, Map.of(), "The text is empty; write something "
                    + "or leave the field out");
            return null;
        }
        if (text.length() > maxLength) {
            this.add(node, path, TemplateProblem.Kind.TEXT_TOO_LONG, Map.of("length", Integer.toString(text.length()),
                    "max", Integer.toString(maxLength)), "The text has " + text.length() + " characters; the "
                    + "maximum here is " + maxLength);
            return null;
        }
        if (text.chars().anyMatch(Character::isISOControl)) {
            this.add(node, path, TemplateProblem.Kind.TEXT_CONTROL, Map.of(), "The text contains a control "
                    + "character such as a line break or a tab; keep it on one line");
            return null;
        }
        return text;
    }

    /**
     * Checks a node's type and refuses anchors and aliases.
     *
     * @param node     the node
     * @param path     its pointer
     * @param expected {@code mapping}, {@code list}, {@code text} or {@code number}
     * @return {@code true} if the node has the expected type and may be read
     */
    private boolean expect(@NotNull final Node node, @NotNull final String path, @NotNull final String expected) {
        if (!this.visited.add(node)) {
            return false;
        }
        if (node.getAnchor().isPresent()) {
            this.add(node, path, TemplateProblem.Kind.ANCHOR, Map.of(), "Templates use no anchors or aliases (&"
                    + node.getAnchor().get().getValue() + "); write the value out where it is needed");
            return false;
        }
        final String found = typeOf(node);
        if (found.equals(expected)) {
            return true;
        }
        final String hint = expected.equals("text") && (found.equals("number") || found.equals("yes-no"))
                ? "; put it in quotes, such as \"" + ((ScalarNode) node).getValue() + "\"" : "";
        this.add(node, path, TemplateProblem.Kind.WRONG_TYPE, Map.of("expected", expected, "found", found),
                "Expected " + article(expected) + " here, but found " + article(found) + hint);
        return false;
    }

    /**
     * Reports a required field that is missing, unless a misspelled field in the same place resembles it.
     *
     * @param owner the mapping that lacks it
     * @param path  the mapping's pointer
     * @param field the field
     */
    private void missing(@NotNull final Node owner, @NotNull final String path, @NotNull final String field) {
        // A misspelled field already says which field it resembles; a second problem for the same mistake is noise.
        final boolean misspelled = this.problems.stream().anyMatch(problem -> problem.kind()
                == TemplateProblem.Kind.UNKNOWN_FIELD && field.equals(problem.arguments().get("suggestion"))
                && problem.path().equals(path + "/" + pointer(problem.arguments().getOrDefault("field", ""))));
        if (misspelled) {
            return;
        }
        this.add(owner, path, TemplateProblem.Kind.MISSING_FIELD, Map.of("field", field), "The field " + field
                + " is missing here; it is required");
    }

    /**
     * Reports a field written twice.
     *
     * @param key   the second key
     * @param path  its pointer
     * @param field the field
     * @param first the first key
     */
    private void duplicate(@NotNull final Node key,
                           @NotNull final String path,
                           @NotNull final String field,
                           @NotNull final Node first) {
        this.add(key, path, TemplateProblem.Kind.DUPLICATE_FIELD, Map.of("field", field, "firstLine",
                Integer.toString(lineOf(first))), "The field " + field + " is written twice; it is already on line "
                + lineOf(first));
    }

    /**
     * Adds a problem at a node.
     *
     * @param node      the node
     * @param path      its pointer
     * @param kind      the kind
     * @param arguments the arguments
     * @param message   the English sentence
     */
    private void add(@NotNull final Node node,
                     @NotNull final String path,
                     @NotNull final TemplateProblem.Kind kind,
                     @NotNull final Map<String, String> arguments,
                     @NotNull final String message) {
        final Mark mark = node.getStartMark().orElse(null);
        final int line = mark == null ? 1 : mark.getLine() + 1;
        final int column = mark == null ? 1 : mark.getColumn() + 1;
        this.problems.add(new TemplateProblem(line, column, path, kind, arguments, message, this.excerpt(line)));
    }

    /**
     * Returns the text of a line.
     *
     * @param line the line, from 1
     * @return the line's text, or the empty string past the end
     */
    @NotNull
    private String excerpt(final int line) {
        return line <= this.lines.size() ? this.lines.get(line - 1) : "";
    }

    // ------------------------------------------------------------------------------------------------------ helpers

    /**
     * Names the type of a node as the messages do.
     *
     * @param node the node
     * @return {@code mapping}, {@code list}, {@code text}, {@code number}, {@code yes-no}, {@code nothing} or
     *         {@code tagged}
     */
    @NotNull
    private static String typeOf(@NotNull final Node node) {
        if (node instanceof MappingNode) {
            return "mapping";
        }
        if (node instanceof SequenceNode) {
            return "list";
        }
        final Tag tag = node.getTag();
        if (Tag.STR.equals(tag)) {
            return "text";
        }
        if (Tag.INT.equals(tag) || Tag.FLOAT.equals(tag)) {
            return "number";
        }
        if (Tag.BOOL.equals(tag)) {
            return "yes-no";
        }
        if (Tag.NULL.equals(tag)) {
            return "nothing";
        }
        return "tagged";
    }

    /**
     * Names a type with its article, for a message.
     *
     * @param type the type's name
     * @return the phrase
     */
    @NotNull
    private static String article(@NotNull final String type) {
        return switch (type) {
            case "mapping" -> "a mapping of fields";
            case "list" -> "a list";
            case "text" -> "a text";
            case "number" -> "a number";
            case "yes-no" -> "a yes-no value";
            case "nothing" -> "nothing";
            default -> "a value with a tag of its own";
        };
    }

    /**
     * Finds a known field spelled like an unknown one: the same ignoring case, or at most two edits away.
     *
     * @param field   the unknown field
     * @param allowed the known fields
     * @return the closest known field, or {@code null}
     */
    @Nullable
    static String suggest(@NotNull final String field, @NotNull final List<String> allowed) {
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (final String candidate : allowed) {
            final int distance = candidate.equalsIgnoreCase(field) ? 0
                    : distance(field.toLowerCase(Locale.ROOT), candidate);
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return bestDistance <= 2 ? best : null;
    }

    /**
     * Computes the edit distance of two short texts, bounded so a long unknown field costs little.
     *
     * @param left  one text
     * @param right the other text
     * @return the number of single-character insertions, deletions and substitutions, or a large number for texts
     *         whose lengths differ by more than two
     */
    private static int distance(@NotNull final String left, @NotNull final String right) {
        if (Math.abs(left.length() - right.length()) > 2 || left.length() > 64) {
            return Integer.MAX_VALUE;
        }
        int[] previous = new int[right.length() + 1];
        for (int column = 0; column <= right.length(); column++) {
            previous[column] = column;
        }
        for (int row = 1; row <= left.length(); row++) {
            final int[] current = new int[right.length() + 1];
            current[0] = row;
            for (int column = 1; column <= right.length(); column++) {
                final int cost = left.charAt(row - 1) == right.charAt(column - 1) ? 0 : 1;
                current[column] = Math.min(Math.min(current[column - 1] + 1, previous[column] + 1),
                        previous[column - 1] + cost);
            }
            previous = current;
        }
        return previous[right.length()];
    }

    /**
     * Returns the key two names in one place are compared by: composed (NFC) and with its case folded, as Parison
     * compares names in a project.
     *
     * @param name the name
     * @return the key
     */
    @NotNull
    static String key(@NotNull final String name) {
        final String composed = Normalizer.normalize(name, Normalizer.Form.NFC);
        return Normalizer.normalize(composed.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
    }

    /**
     * Escapes a field for a JSON Pointer.
     *
     * @param field the field
     * @return the escaped field
     */
    @NotNull
    private static String pointer(@NotNull final String field) {
        return field.replace("~", "~0").replace("/", "~1");
    }

    /**
     * Returns the line of a node, from 1.
     *
     * @param node the node
     * @return the line
     */
    private static int lineOf(@NotNull final Node node) {
        return node.getStartMark().map(mark -> mark.getLine() + 1).orElse(1);
    }

    /**
     * Counts the UTF-8 bytes of a text without encoding it.
     *
     * @param text the text
     * @return the number of bytes, an unpaired surrogate counted as three, as its replacement character
     */
    private static int utf8Length(@NotNull final String text) {
        return text.codePoints().map(point -> point < 0x80 ? 1 : point < 0x800 ? 2 : point < 0x10000 ? 3 : 4).sum();
    }

    /**
     * Splits a text into lines at {@code \n}, {@code \r\n} and {@code \r}, the line breaks of YAML 1.2.
     *
     * @param text the text
     * @return the lines without their breaks
     */
    @NotNull
    private static List<String> lines(@NotNull final String text) {
        final List<String> lines = new ArrayList<>();
        int start = 0;
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                lines.add(text.substring(start, index));
                final boolean pair = character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n';
                index += pair ? 2 : 1;
                start = index;
            } else {
                index++;
            }
        }
        lines.add(text.substring(start));
        return lines;
    }
}
