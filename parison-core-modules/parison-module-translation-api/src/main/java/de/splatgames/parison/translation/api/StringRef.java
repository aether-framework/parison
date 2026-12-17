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

package de.splatgames.parison.translation.api;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A reference to one string of a translation table: the player-facing text another module's records name instead of
 * holding the text themselves, such as a character's name.
 *
 * <p>A module puts a {@code StringRef} into its records: its {@link #CODEC} is marked with
 * {@link TranslationApi#STRING_KIND}, so the core indexes every stored reference with the target
 * {@code <table document id>#<entry id>}. "Used in" lists the documents that name a string, and the table is a
 * {@link DocumentRef} with its own mark, so an archive import points the reference at the table's new id. The entry
 * is named by its stable id, never by its key, so renaming a key never breaks the reference.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * public record Sign(LocationRef place, StringRef text) {
 *     public static final Codec<Sign> CODEC = RecordCodecs.derive(Sign.class);
 * }
 * }</pre>
 *
 * <h2>Stored form</h2>
 * <pre>{@code
 * {"table": {"document": "<table document id>"}, "entry": "<entry's stable id>"}
 * }</pre>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param table the translation table that holds the string
 * @param entry the stable id of the string's entry in the table
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationApi#STRING_KIND
 */
public record StringRef(@NotNull DocumentRef table, @NotNull String entry) {

    /**
     * The codec, marked with {@link TranslationApi#STRING_KIND} and the target {@link #target()}.
     */
    @NotNull
    public static final Codec<StringRef> CODEC = TranslationApi.STRING_KIND.codec(
            RecordCodecs.derive(StringRef.class), StringRef::target);

    /**
     * The JSON Schema of what {@link #CODEC} reads, so that an action can take a string in its input.
     */
    @NotNull
    public static final JsonNode SCHEMA = schema();

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code entry} is not a stable id, the table's id holds a number sign, or
     *                                  the target is longer than a reference allows
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StringRef {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(entry, "entry");
        if (!StableIds.isValid(entry)) {
            throw new IllegalArgumentException("A string's entry is named by its stable id, unlike \"" + entry + "\"");
        }
        if (table.id().indexOf(ReferenceKind.ELEMENT_SEPARATOR) >= 0) {
            throw new IllegalArgumentException("A table document id holds no number sign, unlike \"" + table.id()
                    + "\"");
        }
        if (table.id().length() + 1 + entry.length() > ReferenceKind.MAX_TARGET_LENGTH) {
            throw new IllegalArgumentException("A string's target has at most " + ReferenceKind.MAX_TARGET_LENGTH
                    + " characters");
        }
    }

    /**
     * Returns a reference to an entry of a table.
     *
     * @param tableId the table document's id
     * @param entryId the entry's stable id
     * @return the reference
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if an id breaks the rules of the components
     */
    @NotNull
    @Contract("_, _ -> new")
    public static StringRef of(@NotNull final String tableId, @NotNull final String entryId) {
        return new StringRef(DocumentRef.of(Objects.requireNonNull(tableId, "tableId")), entryId);
    }

    /**
     * Describes the stored form.
     *
     * @return the schema
     */
    @NotNull
    private static ObjectNode schema() {
        final ObjectNode table = JsonNodeFactory.instance.objectNode().put("type", "object");
        table.putObject("properties").putObject("document").put("type", "string")
                .put("description", "The id of the translation table");
        table.putArray("required").add("document");
        final ObjectNode schema = JsonNodeFactory.instance.objectNode().put("type", "object")
                .put("description", "One string of a translation table");
        schema.putObject("properties").set("table", table).putObject("entry").put("type", "string")
                .put("description", "The id of the string's entry in the table");
        schema.putArray("required").add("table").add("entry");
        return schema;
    }

    /**
     * Reads a target id, as the reference index writes it.
     *
     * @param target the target, {@code <table document id>#<entry id>}
     * @return the reference, or empty if the text is no such target
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    public static Optional<StringRef> parse(@NotNull final String target) {
        final int hash = Objects.requireNonNull(target, "target").indexOf(ReferenceKind.ELEMENT_SEPARATOR);
        if (hash <= 0 || hash == target.length() - 1) {
            return Optional.empty();
        }
        try {
            return Optional.of(of(target.substring(0, hash), target.substring(hash + 1)));
        } catch (final IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    /**
     * Returns the target id the reference index keeps.
     *
     * @return {@code <table document id>#<entry id>}
     */
    @NotNull
    @Contract(pure = true)
    public String target() {
        return this.table.id() + ReferenceKind.ELEMENT_SEPARATOR + this.entry;
    }

    /**
     * Writes the target.
     *
     * @return the target id
     */
    @NotNull
    @Override
    public String toString() {
        return this.target();
    }
}
