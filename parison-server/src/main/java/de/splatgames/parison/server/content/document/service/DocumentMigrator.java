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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.dynamic.TaggedDynamic;
import de.splatgames.aether.datafixers.core.AetherDataFixer;
import de.splatgames.aether.datafixers.core.bootstrap.DataFixerRuntimeFactory;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Migrates stored document content to the current data version of its document type with the module's Aether
 * Datafixers bootstrap.
 *
 * <p>The data fixer of a document type is built once, on its first migration, from the bootstrap and current version
 * the module declared, and then reused. Building it runs the bootstrap again, which modules must allow. The fixes of a
 * whole document, of the head of a document stored in parts and of each of its parts are registered under their own
 * type references in the same bootstrap.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentMigrator {

    /**
     * Builds data fixers.
     */
    private static final DataFixerRuntimeFactory FACTORY = new DataFixerRuntimeFactory();

    /**
     * The data fixer of every document type migrated so far.
     */
    @NotNull
    private final Map<DocumentType<?>, AetherDataFixer> fixers = new ConcurrentHashMap<>();

    /**
     * Creates the migrator.
     */
    public DocumentMigrator() {
        // The fixers are built on demand.
    }

    /**
     * Migrates content from an older data version to the current one of its document type.
     *
     * <p>Content of a type stored in parts is its whole form: the head is migrated under the document type's type
     * reference and every part under the type reference of its kind, each on its own; see {@link #migrateHead} and
     * {@link #migratePart}. A part whose key or kind the type does not know is left as it is, for the codec to refuse.
     *
     * @param definition  the document type's definition
     * @param content     the stored content
     * @param fromVersion the data version of {@code content}; lower than the current version
     * @return the migrated content in the current data version
     * @throws IllegalArgumentException if {@code fromVersion} is not lower than the current version
     * @throws RuntimeException if a fix of the module fails; the exception comes from the module's code
     */
    @NotNull
    public JsonNode migrate(@NotNull final DocumentDefinition<?> definition,
                            @NotNull final JsonNode content,
                            final int fromVersion) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(content, "content");
        if (!definition.storedInParts()) {
            return this.update(definition, definition.type().typeReference(), content, fromVersion);
        }
        requireOlder(definition, fromVersion);
        if (!(content instanceof ObjectNode object)) {
            return content;
        }
        final ObjectNode whole = object.deepCopy();
        final JsonNode head = whole.get(DocumentParts.HEAD);
        if (head != null) {
            whole.set(DocumentParts.HEAD, this.migrateHead(definition, head, fromVersion));
        }
        if (whole.get(DocumentParts.PARTS) instanceof ObjectNode parts) {
            for (final String key : List.copyOf(parts.propertyNames())) {
                final Optional<PartKind<?>> kind = PartKey.isValid(key)
                        ? definition.requireParts().kind(PartKey.of(key).kind()) : Optional.empty();
                if (kind.isPresent()) {
                    parts.set(key, this.migratePart(definition, kind.get(), parts.get(key), fromVersion));
                }
            }
        }
        return whole;
    }

    /**
     * Migrates the head of a document stored in parts, under the document type's type reference.
     *
     * @param definition  the document type's definition
     * @param head        the stored head
     * @param fromVersion the data version of {@code head}; lower than the current version
     * @return the migrated head in the current data version
     * @throws IllegalArgumentException if {@code fromVersion} is not lower than the current version
     * @throws RuntimeException if a fix of the module fails; the exception comes from the module's code
     */
    @NotNull
    public JsonNode migrateHead(@NotNull final DocumentDefinition<?> definition,
                                @NotNull final JsonNode head,
                                final int fromVersion) {
        Objects.requireNonNull(definition, "definition");
        return this.update(definition, definition.type().typeReference(), Objects.requireNonNull(head, "head"),
                fromVersion);
    }

    /**
     * Migrates one part of a document stored in parts, under the type reference of its kind.
     *
     * @param definition  the document type's definition
     * @param kind        the part's kind
     * @param part        the stored part
     * @param fromVersion the data version of {@code part}; lower than the current version
     * @return the migrated part in the current data version
     * @throws IllegalArgumentException if {@code fromVersion} is not lower than the current version
     * @throws RuntimeException if a fix of the module fails; the exception comes from the module's code
     */
    @NotNull
    public JsonNode migratePart(@NotNull final DocumentDefinition<?> definition,
                                @NotNull final PartKind<?> kind,
                                @NotNull final JsonNode part,
                                final int fromVersion) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(kind, "kind");
        return this.update(definition, kind.typeReference(definition.type()), Objects.requireNonNull(part, "part"),
                fromVersion);
    }

    /**
     * Runs the fixes registered under one type reference on a value.
     *
     * @param definition  the document type's definition, whose fixer applies
     * @param reference   the type reference of the value
     * @param value       the value
     * @param fromVersion the data version of {@code value}; lower than the current version
     * @return the migrated value
     * @throws IllegalArgumentException if {@code fromVersion} is not lower than the current version
     */
    @NotNull
    private JsonNode update(@NotNull final DocumentDefinition<?> definition,
                            @NotNull final TypeReference reference,
                            @NotNull final JsonNode value,
                            final int fromVersion) {
        requireOlder(definition, fromVersion);
        final DataVersion current = definition.currentVersion();
        final AetherDataFixer fixer = this.fixers.computeIfAbsent(definition.type(),
                type -> FACTORY.create(current, definition.bootstrap()));
        final TaggedDynamic migrated = fixer.update(new TaggedDynamic(reference,
                new Dynamic<>(JsonNodeOps.INSTANCE, value)), new DataVersion(fromVersion), current);
        return (JsonNode) migrated.value().value();
    }

    /**
     * Checks that a data version is older than the current one of a document type.
     *
     * @param definition  the document type's definition
     * @param fromVersion the data version
     * @throws IllegalArgumentException if {@code fromVersion} is not lower than the current version
     */
    private static void requireOlder(@NotNull final DocumentDefinition<?> definition, final int fromVersion) {
        final int current = definition.currentVersion().getVersion();
        if (fromVersion >= current) {
            throw new IllegalArgumentException("Data version " + fromVersion + " is not older than the current "
                    + "version " + current);
        }
    }
}
