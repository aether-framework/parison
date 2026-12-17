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

package de.splatgames.parison.server.content.document.rules.service;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.UniqueKey;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.rules.persistence.KeyStore;
import de.splatgames.parison.server.content.document.service.PayloadMigrator;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Enforces the rules a document type declares about its documents in a project: that a project holds at most one of
 * them ({@link DocumentDefinition#onePerProject()}) and that keys are unique across them
 * ({@link DocumentDefinition#uniqueKeys()}).
 *
 * <p>Every write path that stores a document's content calls
 * {@link #claim(DocumentEntity, DocumentDefinition, Supplier, UserEntity)} in its transaction, after the content is
 * checked and before the transaction commits: the document whose content is kept whole from
 * {@code DocumentService}, the one kept in parts from {@code PartedStorage}. The claim brings the document's rows
 * in {@link KeyStore} in line with the keys its new content holds. A key another document holds is refused with
 * status 409, naming that document to a writer who may read it and to nobody else, and the transaction is rolled
 * back, so nothing is stored and the client keeps the person's values; a key held by a document in the trash is
 * refused the same way, because an undo brings that document back with its keys. The one document of a type is a key
 * as well, so a second one is refused like a second holder of a key.
 *
 * <p>Two saves that race for the same key both pass the first look; the table's unique constraint lets one insert and
 * fails the other, which is answered with the same refusal.
 *
 * <p>Thread-safe: the service has no state of its own beyond its collaborators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class DocumentKeys {

    /**
     * The name of the host's own key that marks the one document of a type that a project may hold. A module's key
     * name never starts with {@code #}, so the two never meet.
     */
    @NotNull
    public static final String ONE = "#one";

    /**
     * The key under {@link #ONE}.
     */
    @NotNull
    static final String ONE_VALUE = "one";

    /**
     * The most characters of a key; the column holds no more.
     */
    public static final int MAX_KEY_LENGTH = 256;

    /**
     * The name of the problem member that lists the keys a refused write wanted, with their holders.
     */
    @NotNull
    public static final String TAKEN = "keysTaken";

    /**
     * The log.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(DocumentKeys.class);

    /**
     * The rows of the keys.
     */
    @NotNull
    private final KeyStore store;

    /**
     * The modules of the server, for the definition of a stored document.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Decodes payloads other modules keep in a document, as every decode of a document does.
     */
    @NotNull
    private final PayloadMigrator payloads;

    /**
     * Tells which modules a project uses.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Tells whether the writer may read the document that holds a key, asked for only when a key is refused.
     */
    @NotNull
    private final ObjectProvider<DocumentGuard> guard;

    /**
     * Creates the service.
     *
     * @param store    the rows of the keys
     * @param registry the modules of the server
     * @param payloads the payload migrator
     * @param projects the projects
     * @param guard    tells whether a writer may read a document, asked for when a refusal is built
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentKeys(@NotNull final KeyStore store,
                        @NotNull final ModuleRegistry registry,
                        @NotNull final PayloadMigrator payloads,
                        @NotNull final ProjectService projects,
                        @NotNull final ObjectProvider<DocumentGuard> guard) {
        this.store = Objects.requireNonNull(store, "store");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.payloads = Objects.requireNonNull(payloads, "payloads");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.guard = Objects.requireNonNull(guard, "guard");
    }

    /**
     * Tells whether a document type declares a rule this service enforces.
     *
     * @param definition the type's definition
     * @return whether it is one per project or declares unique keys
     */
    public static boolean governs(@NotNull final DocumentDefinition<?> definition) {
        return definition.onePerProject() || !definition.uniqueKeys().isEmpty();
    }

    /**
     * Returns the text a document type is stored under in the key rows.
     *
     * @param moduleId the module id
     * @param typeName the type's name
     * @return {@code <module>:<type>}
     */
    @NotNull
    public static String typeOf(@NotNull final String moduleId, @NotNull final String typeName) {
        return moduleId + ":" + typeName;
    }

    /**
     * Returns the key space of a unique key: its type, or for a key shared across types the first of the group's
     * types by name, so every type of the group holds the key in one namespace. Rows a document holds in its type's
     * own space from before its type shared the key are moved into the group's space when the server starts, by
     * {@link KeySpaces}.
     *
     * @param definition the type's definition
     * @param unique     one of its unique keys
     * @return the space, {@code <module>:<type>}
     */
    @NotNull
    public static String space(@NotNull final DocumentDefinition<?> definition, @NotNull final UniqueKey<?> unique) {
        String first = definition.type().name();
        for (final DocumentType<?> other : unique.sharedWith()) {
            if (other.module().equals(definition.type().module()) && other.name().compareTo(first) < 0) {
                first = other.name();
            }
        }
        return typeOf(definition.type().module().value(), first);
    }

    /**
     * Returns the definition of a stored document's type if its module is installed and the type declares a rule.
     *
     * @param document the document
     * @return the definition, or empty if there is nothing to enforce
     */
    @NotNull
    public Optional<DocumentDefinition<?>> governing(@NotNull final DocumentEntity document) {
        if (!ModuleId.isValid(document.moduleId())) {
            return Optional.empty();
        }
        return this.registry.find(ModuleId.of(document.moduleId()))
                .flatMap(module -> Objects.requireNonNull(module.definition()).documents().stream()
                        .filter(type -> type.type().name().equals(document.typeName())).findFirst())
                .<DocumentDefinition<?>>map(found -> found).filter(DocumentKeys::governs);
    }

    /**
     * Returns the document that is the one of its type in a project, in the project or in its trash.
     *
     * @param projectId the project
     * @param moduleId  the module id
     * @param typeName  the type's name
     * @return the holder, or empty if the project has none
     */
    @NotNull
    public Optional<KeyStore.Holder> one(@NotNull final UUID projectId,
                                @NotNull final String moduleId,
                                @NotNull final String typeName) {
        return this.store.holder(projectId, typeOf(moduleId, typeName), ONE, ONE_VALUE)
                .filter(holder -> holder.place() != KeyStore.Place.GONE);
    }

    /**
     * Brings a document's keys in line with its new content, refusing a key another document holds.
     *
     * <p>Called in the transaction that stores the content. Nothing happens for a type that declares no rule. The
     * content is asked for only if the type declares unique keys, so a document kept in parts is assembled only then.
     *
     * @param document   the document, already given its id and project
     * @param definition its type's definition
     * @param whole      returns its whole content in the module's canonical encoding and current data version
     * @param writer     the person on whose request the content is stored, or {@code null} for a change the server
     *                   makes itself; a refusal names a holder only if the writer (or the agent acting for them) may
     *                   read it
     * @throws ApiException with status 409 if another document, in the project or its trash, holds one of the keys or
     *                      is the one of the type; the problem lists them under {@value #TAKEN}, a holder the writer
     *                      may not read without its id and name. Status 422 if the
     *                      module's key function fails or returns a key longer than {@value #MAX_KEY_LENGTH}
     *                      characters
     */
    public void claim(@NotNull final DocumentEntity document,
                      @NotNull final DocumentDefinition<?> definition,
                      @NotNull final Supplier<JsonNode> whole,
                      @Nullable final UserEntity writer) {
        if (!governs(definition)) {
            return;
        }
        final UUID projectId = document.projectId();
        final SortedSet<KeyStore.Key> wanted = this.keysOf(module -> this.projects.uses(projectId, module.value()),
                definition, whole);
        final List<KeyStore.Key> held = this.store.of(document.id());
        final List<KeyStore.Key> released = new ArrayList<>(held);
        released.removeAll(wanted);
        final SortedSet<KeyStore.Key> added = new TreeSet<>(wanted);
        added.removeAll(held);
        final Map<KeyStore.Key, KeyStore.Holder> taken = new LinkedHashMap<>();
        for (final KeyStore.Key key : added) {
            final Optional<KeyStore.Holder> holder = this.store.holder(projectId, key.space(), key.name(), key.value());
            if (holder.isEmpty() || holder.get().documentId().equals(document.id())) {
                continue;
            }
            if (holder.get().place() == KeyStore.Place.GONE
                    && this.store.release(projectId, holder.get().documentId(), key)) {
                continue;
            }
            taken.put(key, holder.get());
        }
        if (!taken.isEmpty()) {
            throw refusal(definition, taken, this.sight(projectId, writer));
        }
        this.store.remove(document.id(), released);
        try {
            this.store.add(projectId, document.id(), added);
        } catch (final DataIntegrityViolationException raced) {
            throw ApiException.conflict("Another change took one of the keys of this document at the same moment; "
                    + "nothing was saved. Load the document again to see which key it was");
        }
    }

    /**
     * Computes the keys a document's content holds, for a check before any document is stored, such as the plan of an
     * import that compares the documents it brings with each other.
     *
     * @param enabled    tells whether a module is turned on where the content goes, for the payloads it keeps there
     * @param definition the type's definition
     * @param whole      returns the content in the module's canonical encoding and current data version
     * @return the keys, sorted, with the marker {@link #ONE} of the one document of a type held once per project
     * @throws ApiException with status 422 if the module's function fails, returns a {@code null} key or a key longer
     *                      than {@value #MAX_KEY_LENGTH} characters
     */
    @NotNull
    public SortedSet<KeyStore.Key> keysOf(@NotNull final Predicate<ModuleId> enabled,
                                 @NotNull final DocumentDefinition<?> definition,
                                 @NotNull final Supplier<JsonNode> whole) {
        return this.typedKeysOf(enabled, definition, whole);
    }

    /**
     * Computes the keys a document's content holds.
     *
     * @param <T>        the content type
     * @param enabled    tells whether a module is turned on where the content goes
     * @param definition the type's definition
     * @param whole      returns the content
     * @return the keys, with the marker of the one document of the type
     * @throws ApiException with status 422 if the module's function fails or a key is too long
     */
    @NotNull
    private <T> SortedSet<KeyStore.Key> typedKeysOf(@NotNull final Predicate<ModuleId> enabled,
                                           @NotNull final DocumentDefinition<T> definition,
                                           @NotNull final Supplier<JsonNode> whole) {
        final SortedSet<KeyStore.Key> keys = new TreeSet<>();
        if (definition.onePerProject()) {
            keys.add(new KeyStore.Key(typeOf(definition.type().module().value(), definition.type().name()), ONE,
                    ONE_VALUE));
        }
        if (definition.uniqueKeys().isEmpty()) {
            return keys;
        }
        final JsonNode content = whole.get();
        final String type = definition.type().id();
        final T value;
        try {
            final Codec<T> codec = definition.codec();
            value = Objects.requireNonNull(this.payloads.during(enabled, "the keys of a " + type,
                    () -> codec.parse(JsonNodeOps.INSTANCE, content)
                    .getOrThrow(message -> new IllegalStateException("The content does not decode: " + message))));
        } catch (final RuntimeException failure) {
            LOG.warn("Decoding a {} for its unique keys failed", type, failure);
            throw ApiException.invalid("The content of the " + type + " cannot be read for its keys; the server log "
                    + "has the details");
        }
        for (final UniqueKey<T> unique : definition.uniqueKeys()) {
            final String space = space(definition, unique);
            final Collection<String> found;
            try {
                found = Objects.requireNonNull(unique.keys().apply(value), "The key function returned null");
            } catch (final RuntimeException failure) {
                LOG.warn("The key function {} of {} failed", unique.name(), type, failure);
                throw ApiException.invalid("The module could not compute the keys \"" + unique.name() + "\" of the "
                        + type + "; the server log has the details");
            }
            for (final String key : found) {
                if (key == null) {
                    LOG.warn("The key function {} of {} returned a null key", unique.name(), type);
                    throw ApiException.invalid("The module returned an empty key \"" + unique.name() + "\" for the "
                            + type + "; the server log has the details");
                }
                if (key.isEmpty()) {
                    // An empty key is no key: a document that has not been given one yet holds none.
                    continue;
                }
                if (key.length() > MAX_KEY_LENGTH) {
                    throw ApiException.invalid("The key \"" + key.substring(0, 32) + "...\" (" + unique.name()
                            + ") is longer than " + MAX_KEY_LENGTH + " characters");
                }
                keys.add(new KeyStore.Key(space, unique.name(), key));
            }
        }
        return keys;
    }

    /**
     * Returns what a writer may read of the documents that hold keys: the read check every document read makes, by
     * the writer's access in the project.
     *
     * @param projectId the project
     * @param writer    the writer, or {@code null} for a change the server makes itself, which sees no holder
     * @return tells whether the writer may read a holder
     */
    @NotNull
    private Predicate<KeyStore.Holder> sight(@NotNull final UUID projectId, @Nullable final UserEntity writer) {
        if (writer == null) {
            return holder -> false;
        }
        final DocumentGuard documents = this.guard.getObject();
        final EffectiveAccess access = documents.access(projectId, writer);
        return holder -> holder.moduleId() != null && holder.typeName() != null && documents.allows(access,
                new DocumentPlace(projectId, holder.documentId(), holder.moduleId(), holder.typeName(),
                        holder.folderId()), Action.READ);
    }

    /**
     * Builds the refusal of keys other documents hold.
     *
     * <p>A holder the writer may not read is listed without its id and name and described as a document the writer
     * cannot see: the key is taken either way, but which document holds it is not the writer's to learn.
     *
     * @param definition the type's definition
     * @param taken      the keys and their holders
     * @param seen       tells whether the writer may read a holder
     * @return the refusal, status 409
     */
    @NotNull
    private static ApiException refusal(@NotNull final DocumentDefinition<?> definition,
                                        @NotNull final Map<KeyStore.Key, KeyStore.Holder> taken,
                                        @NotNull final Predicate<KeyStore.Holder> seen) {
        final List<Map<String, Object>> listed = new ArrayList<>();
        for (final Map.Entry<KeyStore.Key, KeyStore.Holder> entry : taken.entrySet()) {
            final Map<String, Object> member = new LinkedHashMap<>();
            final boolean one = ONE.equals(entry.getKey().name());
            member.put("name", one ? "one per project" : entry.getKey().name());
            if (!one) {
                member.put("key", entry.getKey().value());
            }
            if (seen.test(entry.getValue())) {
                member.put("document", entry.getValue().documentId().toString());
                member.put("documentName", Objects.requireNonNullElse(entry.getValue().name(), ""));
            }
            member.put("inTrash", entry.getValue().place() == KeyStore.Place.TRASH);
            listed.add(member);
        }
        final Map.Entry<KeyStore.Key, KeyStore.Holder> first = taken.entrySet().iterator().next();
        if (ONE.equals(first.getKey().name())) {
            return ApiException.conflict(ProblemType.ONE_PER_PROJECT, oneTaken(definition, first.getValue(),
                    seen.test(first.getValue()))).with(TAKEN, List.copyOf(listed));
        }
        final String holder = describe(first.getValue(), seen.test(first.getValue()));
        final String detail = "The key \"" + first.getKey().value() + "\" (" + first.getKey().name() + ") is held by "
                + holder + (taken.size() > 1 ? ", and " + (taken.size() - 1) + " more of the keys are taken" : "")
                + ". Nothing was saved; choose another key";
        return ApiException.conflict(detail).with(TAKEN, List.copyOf(listed));
    }

    /**
     * Words the refusal of a second document of a type a project holds once, for a person.
     *
     * <p>The type is named as people know it ({@link #spoken(DocumentDefinition)}), never by its id. The holder is
     * named only if the person may read it.
     *
     * @param definition the type's definition
     * @param holder     the document that is the one of the type
     * @param seen       whether the person may read it
     * @return the sentences, each ending with a period
     */
    @NotNull
    private static String oneTaken(@NotNull final DocumentDefinition<?> definition,
                                   @NotNull final KeyStore.Holder holder,
                                   final boolean seen) {
        final String type = spoken(definition);
        final String name = seen && holder.name() != null ? "\"" + holder.name() + "\"" : null;
        final String start = "A project has only one " + type + ", and this project";
        if (holder.place() == KeyStore.Place.TRASH) {
            return start + (name == null ? "'s is in the trash" : "'s is in the trash: " + name)
                    + ". It keeps its place until the trash is emptied. Nothing was saved.";
        }
        return start + (name == null ? " has one already, which you cannot see" : " has one already: " + name)
                + ". Nothing was saved.";
    }

    /**
     * Names a document type for a person in English: its display name, or else its name humanized; never its id.
     *
     * @param definition the type's definition
     * @return the name, such as {@code World}
     */
    @NotNull
    public static String spoken(@NotNull final DocumentDefinition<?> definition) {
        return definition.displayName().map(LocalizedText::text).orElseGet(() -> humanized(definition.type().name()));
    }

    /**
     * Turns a type's name into words, the way a document of a type held once is named when the server creates it.
     *
     * @param typeName the type's name, such as {@code cast_list}
     * @return the words, such as {@code Cast list}
     */
    @NotNull
    public static String humanized(@NotNull final String typeName) {
        return Character.toUpperCase(typeName.charAt(0)) + typeName.substring(1).replace('_', ' ').replace('-', ' ');
    }

    /**
     * Describes the holder of a key for a person.
     *
     * @param holder the holder
     * @param seen   whether the person may read it
     * @return the description
     */
    @NotNull
    private static String describe(@NotNull final KeyStore.Holder holder, final boolean seen) {
        final String name = !seen ? "a document you cannot see"
                : holder.name() == null ? "a document" : "the document \"" + holder.name() + "\"";
        return holder.place() == KeyStore.Place.TRASH
                ? name + " in the trash, which keeps its keys until the trash is emptied"
                : name;
    }
}
