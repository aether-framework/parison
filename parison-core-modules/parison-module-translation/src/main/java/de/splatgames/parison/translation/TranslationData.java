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

package de.splatgames.parison.translation;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The data versions of translation tables.
 *
 * <p>When the stored form of {@link TranslationTable} changes, the version rises, a schema for the new version is
 * added, and a fix from the previous version migrates the documents written before.
 * <ul>
 *   <li>Version 1 stored every text as a string: {@code "texts": {"en": "Fire!", "de": "Feuer!"}}.</li>
 *   <li>Version 2 stores every text as an object with its state, adds {@code review} to the table and
 *       {@code speaker}, {@code maxLength} and {@code earlierSources} to entries, as described on
 *       {@link TranslationTable}.</li>
 *   <li>Version 3 adds {@code owner} to entries: the owner of a row another module owns.</li>
 *   <li>Version 4 adds {@code speakerRef} to entries: the document of another module that speaks the line, beside
 *       the speaker typed in.</li>
 *   <li>Version 5 names why an owned row is set aside, {@code aside}, instead of the mark {@code retired}, and adds
 *       {@code context} to entries: what the module that owns the row says to translators.</li>
 * </ul>
 *
 * <h2>From version 1 to 2</h2>
 * <ol>
 *   <li>Every text string becomes {@code {"text": <string>}}.</li>
 *   <li>Every translation gets the {@linkplain TextHash hash} of its entry's current source text as its
 *       {@linkplain TranslationTable.Text#basis() basis}, when the entry has a source text that is not empty: there
 *       is no history to tell otherwise, so the translations people wrote are taken as written against the source
 *       they see. The version 1 example becomes
 *       {@code "texts": {"en": {"text": "Fire!"}, "de": {"text": "Feuer!", "basis": "685d84c2e78e8ec9"}}}.</li>
 *   <li>No text becomes a draft or approved, and the table does not ask for reviews.</li>
 *   <li>An unknown field of version 1 named like a field version 2 knows keeps its name only when version 2 reads and
 *       writes its value back unchanged: {@code review} when it is {@code true}, {@code speaker} when it is a valid
 *       speaker, {@code maxLength} when it is a whole number in range. Otherwise it is renamed to
 *       {@code v1.<name>}, or {@code v1.v1.<name>} if that name is taken too, and stays in its place among the
 *       fields as an unknown field instead of failing to decode or changing meaning. {@code earlierSources} is
 *       always renamed: no version 1 translation has a basis that could refer to it, so version 2 would drop it.
 *       Texts were strings, so their fields cannot collide.</li>
 *   <li>Every other field, known or unknown, at table and entry level passes through unchanged and in its order.</li>
 * </ol>
 * Content that does not have the shape of a version 1 table, such as a text that is not a string, is left as it is,
 * so decoding reports it as before.
 *
 * <h2>From version 2 to 3</h2>
 * A field {@code owner} of an entry of version 2 was an unknown field, never an owner: a row becomes owned only through
 * Translation's action for owned texts. It is renamed to {@code v2.owner}, or {@code v2.v2.owner} if that name is
 * taken too, and stays in its place among the fields as an unknown field, so no row of version 2 claims an owner it
 * never had. Everything else passes through unchanged and in its order.
 *
 * <h2>From version 3 to 4</h2>
 * A field {@code speakerRef} of an entry of version 3 was an unknown field, never a reference: a speaker becomes a
 * reference only when someone picks one. It is renamed to {@code v3.speakerRef}, or {@code v3.v3.speakerRef} if that
 * name is taken too, and stays in its place among the fields as an unknown field. Every speaker typed in, the field
 * {@code speaker}, stays exactly as it was: version 4 keeps it beside a reference as the name shown when no module
 * names the speaker. Everything else passes through unchanged and in its order.
 *
 * <h2>From version 4 to 5</h2>
 * A row was marked {@code "retired": true} only while its owner was in the trash, so the mark becomes
 * {@code "aside": ["owner-trashed"]}, and a {@code false} one goes. A field {@code context} of an entry of version 4
 * was an unknown field, never an owner's word; it is renamed to {@code v4.context}, or {@code v4.v4.context} if that
 * name is taken too, and stays in its place. Everything else passes through unchanged and in its order.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TranslationData implements DataFixerBootstrap {

    /**
     * The current data version of translation tables.
     */
    public static final DataVersion CURRENT = new DataVersion(5);

    /**
     * The data version whose owners say with one mark that their document is in the trash and whose entries have no
     * context.
     */
    static final DataVersion SPEAKER_REFS = new DataVersion(4);

    /**
     * The data version whose entries have an owner and no speaker reference.
     */
    static final DataVersion OWNERS = new DataVersion(3);

    /**
     * The data version whose texts are objects with their state and whose entries have no owner.
     */
    static final DataVersion TEXT_OBJECTS = new DataVersion(2);

    /**
     * The first data version, whose texts are strings.
     */
    static final DataVersion TEXTS_AS_STRINGS = new DataVersion(1);

    /**
     * The prefix of an unknown field renamed because version 2 knows its name.
     */
    static final String RENAMED_PREFIX = "v1.";

    /**
     * The prefix of an unknown field renamed because version 3 knows its name.
     */
    static final String OWNER_RENAMED_PREFIX = "v2.";

    /**
     * The prefix of an unknown field renamed because version 4 knows its name.
     */
    static final String SPEAKER_REF_RENAMED_PREFIX = "v3.";

    /**
     * The prefix of an unknown field renamed because version 5 knows its name.
     */
    static final String CONTEXT_RENAMED_PREFIX = "v4.";

    /**
     * Creates the bootstrap.
     */
    public TranslationData() {
        // Stateless: the bootstrap only registers schemas and fixes.
    }

    /**
     * Registers the schemas of versions 1 to 5.
     *
     * @param schemas the registry to register into
     */
    @Override
    public void registerSchemas(@NotNull final SchemaRegistry schemas) {
        schemas.register(new Schema(TEXTS_AS_STRINGS, new SimpleTypeRegistry()));
        schemas.register(new Schema(TEXT_OBJECTS, new SimpleTypeRegistry()));
        schemas.register(new Schema(OWNERS, new SimpleTypeRegistry()));
        schemas.register(new Schema(SPEAKER_REFS, new SimpleTypeRegistry()));
        schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
    }

    /**
     * Registers the fixes from version 1 to 2, 2 to 3, 3 to 4 and 4 to 5 under the table's type reference.
     *
     * @param fixes the registrar to register into
     */
    @Override
    public void registerFixes(@NotNull final FixRegistrar fixes) {
        fixes.register(TranslationModule.TABLE.typeReference(), new TextObjects());
        fixes.register(TranslationModule.TABLE.typeReference(), new OwnerFields());
        fixes.register(TranslationModule.TABLE.typeReference(), new SpeakerRefFields());
        fixes.register(TranslationModule.TABLE.typeReference(), new AsideReasons());
    }

    /**
     * Migrates a version 1 table to the current version, as described on {@link TranslationData}.
     *
     * @param <T>   the data representation
     * @param table the version 1 table
     * @return the current table, or {@code table} itself if it is not a map
     */
    @NotNull
    public static <T> Dynamic<T> migrate(@NotNull final Dynamic<T> table) {
        return asideReasons(speakerRefs(ownerFields(textObjects(table))));
    }

    /**
     * Migrates a version 3 table to version 4: the field {@code speakerRef} of an entry is renamed and every typed
     * speaker is kept, as described on {@link TranslationData}.
     *
     * @param <T>   the data representation
     * @param table the version 3 table
     * @return the version 4 table, or {@code table} itself if it is not a map
     */
    @NotNull
    static <T> Dynamic<T> speakerRefs(@NotNull final Dynamic<T> table) {
        return renameEntryField(table, "speakerRef", SPEAKER_REF_RENAMED_PREFIX);
    }

    /**
     * Migrates a version 4 table to version 5: the mark {@code retired} of an owner becomes the reason that its
     * document is in the trash, and the field {@code context} of an entry is renamed, as described on
     * {@link TranslationData}.
     *
     * @param <T>   the data representation
     * @param table the version 4 table
     * @return the version 5 table, or {@code table} itself if it is not a map
     */
    @NotNull
    static <T> Dynamic<T> asideReasons(@NotNull final Dynamic<T> table) {
        final Dynamic<T> renamed = renameEntryField(table, "context", CONTEXT_RENAMED_PREFIX);
        if (!renamed.isMap()) {
            return renamed;
        }
        return rebuild(renamed, CONTEXT_RENAMED_PREFIX, (name, value) -> {
            if (!name.equals("entries") || !value.isList()) {
                return new Field<>(name, value);
            }
            return new Field<>(name, value.createList(value.asListStream().result().orElseThrow()
                    .map(entry -> entry.isMap() ? rebuild(entry, CONTEXT_RENAMED_PREFIX,
                            (field, content) -> new Field<>(field, field.equals("owner") ? withReason(content)
                                    : content)) : entry)));
        });
    }

    /**
     * Returns the owner of a version 4 entry as version 5 stores it.
     *
     * @param <T>   the data representation
     * @param owner the stored owner
     * @return the owner with the reason instead of the mark, or {@code owner} itself if it has no mark
     */
    @NotNull
    private static <T> Dynamic<T> withReason(@NotNull final Dynamic<T> owner) {
        final Optional<Dynamic<T>> mark = owner.isMap() ? owner.getOptional("retired") : Optional.empty();
        if (mark.isEmpty() || mark.get().asBoolean().isError()) {
            return owner;
        }
        final Dynamic<T> unmarked = owner.remove("retired");
        return isTrue(mark.get())
                ? unmarked.set("aside", owner.createList(Stream.of(owner.createString("owner-trashed"))))
                : unmarked;
    }

    /**
     * Migrates a version 2 table to version 3: the field {@code owner} of an entry is renamed, as described on
     * {@link TranslationData}.
     *
     * @param <T>   the data representation
     * @param table the version 2 table
     * @return the version 3 table, or {@code table} itself if it is not a map
     */
    @NotNull
    static <T> Dynamic<T> ownerFields(@NotNull final Dynamic<T> table) {
        return renameEntryField(table, "owner", OWNER_RENAMED_PREFIX);
    }

    /**
     * Renames one field of every entry of a table to a free name with a prefix, keeping its place among the fields;
     * the table's own fields and every other field stay as they are.
     *
     * @param <T>    the data representation
     * @param table  the table
     * @param field  the name of the entry field to rename
     * @param prefix the prefix of the new name
     * @return the new table, or {@code table} itself if it is not a map
     */
    @NotNull
    private static <T> Dynamic<T> renameEntryField(@NotNull final Dynamic<T> table,
                                                   @NotNull final String field,
                                                   @NotNull final String prefix) {
        if (!table.isMap()) {
            return table;
        }
        return rebuild(table, prefix, (name, value) -> {
            if (name.equals("entries") && value.isList()) {
                final List<Dynamic<T>> entries = new ArrayList<>();
                value.asListStream().result().orElseThrow().forEach(entry -> entries.add(entry.isMap()
                        ? rebuild(entry, prefix,
                                (entryField, content) -> new Field<>(entryField.equals(field) ? null : entryField,
                                        content))
                        : entry));
                return new Field<>(name, value.createList(entries.stream()));
            }
            return new Field<>(name, value);
        });
    }

    /**
     * Migrates a version 1 table to version 2, as described on {@link TranslationData}.
     *
     * @param <T>   the data representation
     * @param table the version 1 table
     * @return the version 2 table, or {@code table} itself if it is not a map
     */
    @NotNull
    static <T> Dynamic<T> textObjects(@NotNull final Dynamic<T> table) {
        if (!table.isMap()) {
            return table;
        }
        final Optional<String> sourceLocale = table.getOptional("sourceLocale").flatMap(value -> value.asString()
                .result());
        return rebuild(table, RENAMED_PREFIX, (name, value) -> {
            if (name.equals("review")) {
                return new Field<>(isTrue(value) ? name : null, value);
            }
            if (name.equals("entries") && value.isList()) {
                final List<Dynamic<T>> entries = new ArrayList<>();
                value.asListStream().result().orElseThrow()
                        .forEach(entry -> entries.add(migrateEntry(entry, sourceLocale)));
                return new Field<>(name, value.createList(entries.stream()));
            }
            return new Field<>(name, value);
        });
    }

    /**
     * Migrates one entry: its texts to objects with a basis, and its colliding unknown fields renamed.
     *
     * @param <T>          the data representation
     * @param entry        the version 1 entry
     * @param sourceLocale the table's source locale, if it is a string
     * @return the version 2 entry, or {@code entry} itself if it is not a map
     */
    @NotNull
    private static <T> Dynamic<T> migrateEntry(@NotNull final Dynamic<T> entry,
                                               @NotNull final Optional<String> sourceLocale) {
        if (!entry.isMap()) {
            return entry;
        }
        final Optional<String> basis = sourceLocale
                .flatMap(locale -> entry.getOptional("texts").flatMap(texts -> texts.getOptional(locale)))
                .flatMap(source -> source.isString() ? source.asString().result() : Optional.empty())
                .filter(source -> !source.isEmpty())
                .map(TextHash::of);
        return rebuild(entry, RENAMED_PREFIX, (name, value) -> switch (name) {
            case "texts" -> new Field<>(name, value.isMap() ? migrateTexts(value, sourceLocale, basis) : value);
            case "speaker" -> new Field<>(isSpeaker(value) ? name : null, value);
            case "maxLength" -> new Field<>(isMaxLength(value) ? name : null, value);
            case "earlierSources" -> new Field<>(null, value);
            default -> new Field<>(name, value);
        });
    }

    /**
     * Turns the text strings of an entry into text objects.
     *
     * @param <T>          the data representation
     * @param texts        the version 1 texts, a map
     * @param sourceLocale the table's source locale, if it is a string
     * @param basis        the hash of the entry's source text, if it has one
     * @return the version 2 texts, in the same order
     */
    @NotNull
    private static <T> Dynamic<T> migrateTexts(@NotNull final Dynamic<T> texts,
                                               @NotNull final Optional<String> sourceLocale,
                                               @NotNull final Optional<String> basis) {
        return rebuild(texts, RENAMED_PREFIX, (locale, value) -> {
            if (!value.isString()) {
                return new Field<>(locale, value);
            }
            Dynamic<T> text = value.emptyMap().set("text", value);
            if (basis.isPresent() && !sourceLocale.orElseThrow().equals(locale)) {
                text = text.set("basis", value.createString(basis.get()));
            }
            return new Field<>(locale, text);
        });
    }

    /**
     * Tells whether a value is the boolean {@code true}, the only value of {@code review} that version 2 writes.
     *
     * @param <T>   the data representation
     * @param value the value
     * @return {@code true} if it is {@code true}
     */
    private static <T> boolean isTrue(@NotNull final Dynamic<T> value) {
        return value.isBoolean() && value.asBoolean().result().orElse(false);
    }

    /**
     * Tells whether a value is a valid speaker of version 2.
     *
     * @param <T>   the data representation
     * @param value the value
     * @return {@code true} if it is a string that is a valid speaker
     */
    private static <T> boolean isSpeaker(@NotNull final Dynamic<T> value) {
        return value.isString() && value.asString().result().filter(TranslationTable::isValidSpeaker).isPresent();
    }

    /**
     * Tells whether a value is a valid maximum length of version 2.
     *
     * @param <T>   the data representation
     * @param value the value
     * @return {@code true} if it is a number with a whole value from 1 to
     *         {@value TranslationTable#MAX_LENGTH_LIMIT}
     */
    private static <T> boolean isMaxLength(@NotNull final Dynamic<T> value) {
        if (!value.isNumber()) {
            return false;
        }
        final Optional<Number> number = value.asNumber().result();
        if (number.isEmpty()) {
            return false;
        }
        return TranslationTable.maxLengthOf(number.get()).isPresent();
    }

    /**
     * Rebuilds a map field by field, in its order, with each field's name and value replaced as a function says; a
     * {@code null} name renames the field to a free {@code v1.} name.
     *
     * @param <T>     the data representation
     * @param map     the map
     * @param prefix  the prefix of a renamed field's new name
     * @param replace computes the new name, or {@code null} to rename, and the new value of each field
     * @return the new map
     */
    @NotNull
    private static <T> Dynamic<T> rebuild(@NotNull final Dynamic<T> map,
                                          @NotNull final String prefix,
                                          @NotNull final FieldReplacer<T> replace) {
        final List<Pair<Dynamic<T>, Dynamic<T>>> fields = map.asMapStream().result().map(Stream::toList)
                .orElse(List.of());
        final Set<String> names = new HashSet<>();
        for (final Pair<Dynamic<T>, Dynamic<T>> field : fields) {
            field.first().asString().result().ifPresent(names::add);
        }
        Dynamic<T> result = map.emptyMap();
        for (final Pair<Dynamic<T>, Dynamic<T>> field : fields) {
            final Optional<String> name = field.first().asString().result();
            if (name.isEmpty()) {
                return map;
            }
            final Field<T> replaced = replace.replace(name.get(), field.second());
            String newName = replaced.name();
            if (newName == null) {
                newName = prefix + name.get();
                while (names.contains(newName)) {
                    newName = prefix + newName;
                }
                names.add(newName);
            }
            result = result.set(newName, replaced.value());
        }
        return result;
    }

    /**
     * Computes the new name and value of one field of a map.
     *
     * @param <T> the data representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface FieldReplacer<T> {

        /**
         * Computes the new name and value of a field.
         *
         * @param name  the field's name
         * @param value the field's value
         * @return the new name, {@code null} to rename the field because version 2 cannot keep it, and the new value
         */
        @NotNull
        Field<T> replace(@NotNull final String name, @NotNull final Dynamic<T> value);
    }

    /**
     * The new name and value of one field of a map.
     *
     * @param <T>   the data representation
     * @param name  the new name, or {@code null} to rename the field to a free {@code v1.} name
     * @param value the new value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Field<T>(@Nullable String name, @NotNull Dynamic<T> value) {
    }

    /**
     * The fix from version 1 to 2, described on {@link TranslationData}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class TextObjects implements DataFix<Object> {

        /**
         * Creates the fix.
         */
        TextObjects() {
            // Stateless.
        }

        /**
         * Returns the name of the fix.
         *
         * @return {@code text-objects}
         */
        @NotNull
        @Override
        public String name() {
            return "text-objects";
        }

        /**
         * Returns the version the fix starts at.
         *
         * @return version 1
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return TEXTS_AS_STRINGS;
        }

        /**
         * Returns the version the fix leads to.
         *
         * @return version 2
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return TEXT_OBJECTS;
        }

        /**
         * Migrates a version 1 table.
         *
         * @param type    the type of the input, the table's
         * @param input   the version 1 table
         * @param context the fixer context
         * @return the version 2 table
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return textObjects(input);
        }
    }

    /**
     * The fix from version 2 to 3, renaming the unknown field {@code owner} of an entry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class OwnerFields implements DataFix<Object> {

        /**
         * Creates the fix.
         */
        OwnerFields() {
            // Stateless.
        }

        /**
         * Returns the fix's name.
         *
         * @return {@code owner-fields}
         */
        @NotNull
        @Override
        public String name() {
            return "owner-fields";
        }

        /**
         * Returns version 2.
         *
         * @return version 2
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return TEXT_OBJECTS;
        }

        /**
         * Returns version 3.
         *
         * @return version 3
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return OWNERS;
        }

        /**
         * Migrates a version 2 table.
         *
         * @param type    the type reference
         * @param input   the version 2 table
         * @param context the context
         * @return the version 3 table
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return ownerFields(input);
        }
    }

    /**
     * The fix from version 3 to 4, renaming the unknown field {@code speakerRef} of an entry and keeping every typed
     * speaker.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class SpeakerRefFields implements DataFix<Object> {

        /**
         * Creates the fix.
         */
        SpeakerRefFields() {
            // Stateless.
        }

        /**
         * Returns the fix's name.
         *
         * @return {@code speaker-ref-fields}
         */
        @NotNull
        @Override
        public String name() {
            return "speaker-ref-fields";
        }

        /**
         * Returns version 3.
         *
         * @return version 3
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return OWNERS;
        }

        /**
         * Returns version 4.
         *
         * @return version 4
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return SPEAKER_REFS;
        }

        /**
         * Migrates a version 3 table.
         *
         * @param type    the type reference
         * @param input   the version 3 table
         * @param context the context
         * @return the version 4 table
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return speakerRefs(input);
        }
    }

    /**
     * The fix from version 5 to 5, naming why an owned row is set aside and renaming the unknown field
     * {@code context} of an entry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class AsideReasons implements DataFix<Object> {

        /**
         * Creates the fix.
         */
        AsideReasons() {
            // Stateless.
        }

        /**
         * Returns the fix's name.
         *
         * @return {@code aside-reasons}
         */
        @NotNull
        @Override
        public String name() {
            return "aside-reasons";
        }

        /**
         * Returns version 4.
         *
         * @return version 4
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return SPEAKER_REFS;
        }

        /**
         * Returns version 5.
         *
         * @return version 5
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return CURRENT;
        }

        /**
         * Migrates a version 4 table.
         *
         * @param type    the type reference
         * @param input   the version 4 table
         * @param context the context
         * @return the version 5 table
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return asideReasons(input);
        }
    }
}
