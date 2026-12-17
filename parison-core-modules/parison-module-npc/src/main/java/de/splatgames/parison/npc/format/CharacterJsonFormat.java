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

package de.splatgames.parison.npc.format;

import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.text.TreeText;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.character.CharacterData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The canonical JSON file of a character or an archetype, which reads back into exactly the content it was written
 * from.
 *
 * <p>The file is one object: a marker naming the format and its version, the document type, the data version of the
 * content and the content itself, in the same form Parison stores it. Aspects of modules that are not installed are
 * written and read like any other, so a file passes through a project without the module unchanged.
 *
 * <pre>{@code
 * {
 *   "format" : "parison.character",
 *   "formatVersion" : 1,
 *   "type" : "core.npc:character",
 *   "dataVersion" : 2,
 *   "content" : { ... }
 * }
 * }</pre>
 *
 * <p>Reading accepts files of older data versions and brings them up to date with the same data fixes Parison runs
 * on stored documents; a file of a newer data version, of another document type or of another format version is
 * refused with a message, never guessed at.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterJsonFormat implements DocumentFormat<CharacterContent> {

    /**
     * The marker the file's {@code format} member carries.
     */
    static final String MARKER = "parison.character";

    /**
     * The version of the file's layout this class writes and reads.
     */
    static final int FORMAT_VERSION = 1;

    /**
     * Receives the fixes' messages, which a file read has no place to show.
     */
    private static final DataFixerContext QUIET = new Quiet();

    /**
     * The document type the format writes and reads.
     */
    @NotNull
    private final DocumentType<CharacterContent> type;

    /**
     * The file's path.
     */
    @NotNull
    private final String path;

    /**
     * Creates the format of a document type.
     *
     * @param type {@link NpcApi#CHARACTER} or {@link NpcApi#ARCHETYPE}
     * @throws NullPointerException     if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is neither
     */
    public CharacterJsonFormat(@NotNull final DocumentType<CharacterContent> type) {
        this.type = Objects.requireNonNull(type, "type");
        if (type.equals(NpcApi.CHARACTER)) {
            this.path = "character.json";
        } else if (type.equals(NpcApi.ARCHETYPE)) {
            this.path = "archetype.json";
        } else {
            throw new IllegalArgumentException("Not a character type: " + type);
        }
    }

    /**
     * Returns the name the format is chosen by in exports and imports.
     *
     * @return {@code json}
     */
    @NotNull
    @Override
    public String name() {
        return "json";
    }

    /**
     * Returns the name people see for the format.
     *
     * @return {@code Parison JSON}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Parison JSON";
    }

    /**
     * Returns the translations of the display name, by language.
     *
     * @return the German display name
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "Parison-JSON");
    }

    /**
     * Returns a short explanation of what the format writes.
     *
     * @return what the file holds
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("The complete document as one JSON file that imports back without loss.");
    }

    /**
     * Returns the translations of the description, by language.
     *
     * @return the German description
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of("de", "Das vollständige Dokument als eine JSON-Datei, die sich verlustfrei wieder einlesen "
                + "lässt.");
    }

    /**
     * Writes the content as files.
     *
     * @param content the content
     * @return the file {@code character.json} or {@code archetype.json}
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final CharacterContent content) {
        Objects.requireNonNull(content, "content");
        final JsonNode encoded = CharacterContent.CODEC.encodeStart(JsonNodeOps.INSTANCE, content).result()
                .orElseThrow(() -> new IllegalStateException("The content cannot be encoded"));
        final ObjectNode file = JsonNodeFactory.instance.objectNode();
        file.put("format", MARKER);
        file.put("formatVersion", FORMAT_VERSION);
        file.put("type", this.type.id());
        file.put("dataVersion", CharacterData.CURRENT.getVersion());
        file.set("content", encoded);
        return FileSet.builder().text(this.path, TreeText.json(file)).build();
    }

    /**
     * Tells whether the format reads files back into content.
     *
     * @return {@code true}
     */
    @Override
    public boolean canRead() {
        return true;
    }

    /**
     * Reads files back into the content of an existing document.
     *
     * @param files   the file
     * @param current the content the file replaces; not used, the file holds the complete content
     * @return the content, or an error saying why the file is refused
     */
    @NotNull
    @Override
    public DataResult<CharacterContent> read(@NotNull final FileSet files, @NotNull final CharacterContent current) {
        return this.parse(files);
    }

    /**
     * Reads files into the content of a new document.
     *
     * @param files   the file
     * @param initial the initial content; not used, the file holds the complete content
     * @return the content, or an error saying why the file is refused
     */
    @NotNull
    @Override
    public DataResult<CharacterContent> readNew(@NotNull final FileSet files, @NotNull final CharacterContent initial) {
        return this.parse(files);
    }

    /**
     * Reads files into the content of a new document.
     *
     * @param files   the file
     * @param initial the initial content; not used, the file holds the complete content
     * @param context not used
     * @return the content, or an error saying why the file is refused
     */
    @NotNull
    @Override
    public DataResult<CharacterContent> readNew(@NotNull final FileSet files,
                                                @NotNull final CharacterContent initial,
                                                @NotNull final FormatContext context) {
        return this.parse(files);
    }

    /**
     * Describes the files the format writes.
     *
     * @return the single file
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file(this.path);
    }

    /**
     * Describes how an import recognizes files of this format.
     *
     * @return JSON files that carry the marker and this document type
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        final String marker = "\"" + MARKER + "\"";
        final String typeId = "\"" + this.type.id() + "\"";
        return Optional.of(FileRecognition.extensions("json")
                .sniff(head -> head.text().contains(marker) && head.text().contains(typeId)));
    }

    /**
     * Reads the file.
     *
     * @param files the files
     * @return the content, or an error
     */
    @NotNull
    private DataResult<CharacterContent> parse(@NotNull final FileSet files) {
        final String name = files.contains(this.path) || files.size() != 1 ? this.path : files.paths().getFirst();
        final String text;
        try {
            text = files.text(name);
        } catch (final RuntimeException failure) {
            return DataResult.error(name + " is not a text file");
        }
        if (text == null) {
            return DataResult.error("There is no file " + this.path);
        }
        final DataResult<JsonNode> tree = TreeText.parseJson(text);
        if (tree.isError()) {
            return DataResult.error(name + " is not valid JSON: " + tree.error().orElse(""));
        }
        final JsonNode root = tree.result().orElseThrow();
        if (!root.isObject()) {
            return DataResult.error(name + " is not a JSON object");
        }
        if (!MARKER.equals(string(root, "format"))) {
            return DataResult.error(name + " is not a Parison character file: \"format\" is not \"" + MARKER + "\"");
        }
        final JsonNode formatVersion = root.get("formatVersion");
        if (formatVersion == null || !formatVersion.isInt() || formatVersion.intValue() != FORMAT_VERSION) {
            return DataResult.error(name + " has a format version this Parison cannot read; it reads version "
                    + FORMAT_VERSION);
        }
        final String typeId = string(root, "type");
        if (!this.type.id().equals(typeId)) {
            return DataResult.error(name + " holds a " + (typeId == null ? "document of no type" : typeId)
                    + ", not a " + this.type.id());
        }
        final JsonNode dataVersion = root.get("dataVersion");
        final int current = CharacterData.CURRENT.getVersion();
        if (dataVersion == null || !dataVersion.isInt() || dataVersion.intValue() < 1) {
            return DataResult.error(name + " has no valid \"dataVersion\"");
        }
        if (dataVersion.intValue() > current) {
            return DataResult.error(name + " was written by a newer Parison (data version " + dataVersion.intValue()
                    + "); this one reads up to " + current);
        }
        JsonNode content = root.get("content");
        if (content == null || !content.isObject()) {
            return DataResult.error(name + " has no \"content\" object");
        }
        try {
            if (dataVersion.intValue() < current) {
                content = this.migrate(content, dataVersion.intValue());
            }
            final DataResult<CharacterContent> parsed = CharacterContent.CODEC.parse(JsonNodeOps.INSTANCE, content);
            if (parsed.isError()) {
                return DataResult.error(name + ": " + parsed.error().orElse("the content is not valid"));
            }
            return parsed;
        } catch (final RuntimeException failure) {
            return DataResult.error(name + ": the content is not valid: " + failure.getMessage());
        }
    }

    /**
     * Brings content of an older data version up to date.
     *
     * <p>The fixes are the ones the document type registers with the host, applied in the order of their versions.
     * They are run here directly rather than through a data fixer runtime, which needs a logging library modules
     * do not carry.
     *
     * @param content     the content
     * @param fromVersion its data version, older than the current one
     * @return the content at the current data version
     * @throws IllegalStateException if a version between has no fix
     */
    @NotNull
    @SuppressWarnings("unchecked") // the fixes of character documents read any representation, JSON trees included
    private JsonNode migrate(@NotNull final JsonNode content, final int fromVersion) {
        final TypeReference reference = this.type.typeReference();
        final Collected collected = new Collected(reference);
        new CharacterData(reference).registerFixes(collected);
        final List<DataFix<?>> fixes = collected.fixes;
        fixes.sort(Comparator.comparing(DataFix::fromVersion));
        Dynamic<JsonNode> data = new Dynamic<>(JsonNodeOps.INSTANCE, content.deepCopy());
        int version = fromVersion;
        for (final DataFix<?> fix : fixes) {
            if (fix.fromVersion().getVersion() < version) {
                continue;
            }
            if (fix.fromVersion().getVersion() > version) {
                throw new IllegalStateException("No data fix leads from data version " + version);
            }
            data = ((DataFix<JsonNode>) fix).apply(reference, data, QUIET);
            version = fix.toVersion().getVersion();
        }
        if (version < CharacterData.CURRENT.getVersion()) {
            throw new IllegalStateException("No data fix leads from data version " + version);
        }
        return data.value();
    }

    /**
     * Reads a text member.
     *
     * @param root the object
     * @param name the member's name
     * @return its text, or {@code null} if it is missing or not a string
     */
    @Nullable
    private static String string(@NotNull final JsonNode root, @NotNull final String name) {
        final JsonNode member = root.get(name);
        return member != null && member.isString() ? member.stringValue() : null;
    }

    /**
     * Receives the fixes' messages and drops them, since a file read has no place to show them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Quiet implements DataFixerContext {

        /**
         * Creates the context.
         */
        Quiet() {
        }

        /**
         * Drops a message.
         *
         * @param message   the message
         * @param arguments its arguments
         */
        @Override
        public void info(@NotNull final String message, @NotNull final Object... arguments) {
            // A read reports only whether the file is accepted.
        }

        /**
         * Drops a warning.
         *
         * @param message   the warning
         * @param arguments its arguments
         */
        @Override
        public void warn(@NotNull final String message, @NotNull final Object... arguments) {
            // A read reports only whether the file is accepted.
        }
    }

    /**
     * Collects the fixes a document type registers for its own type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Collected implements FixRegistrar {

        /**
         * The type whose fixes are kept.
         */
        @NotNull
        private final TypeReference reference;

        /**
         * The fixes, in the order they were registered.
         */
        @NotNull
        private final List<DataFix<?>> fixes = new ArrayList<>();

        /**
         * Creates an empty collection.
         *
         * @param reference the type whose fixes are kept
         */
        Collected(@NotNull final TypeReference reference) {
            this.reference = reference;
        }

        /**
         * Keeps a fix if it is one of the type's.
         *
         * @param type the type the fix applies to
         * @param fix  the fix
         */
        @Override
        public void register(@NotNull final TypeReference type, @NotNull final DataFix<?> fix) {
            if (type.equals(this.reference)) {
                this.fixes.add(fix);
            }
        }

        /**
         * Keeps the fixes that are the type's.
         *
         * @param type the type the fixes apply to
         * @param all  the fixes
         */
        @Override
        public void registerAll(@NotNull final TypeReference type,
                                @NotNull final Iterable<? extends DataFix<?>> all) {
            all.forEach(fix -> this.register(type, fix));
        }
    }
}
