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

package de.splatgames.parison.module.api.reference;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Names what a reference in a module's record points at: a file of the project, or a thing a module defines, such as
 * a location on a map or a character.
 *
 * <p>Parison keeps an index of every reference in every document. It knows a value is a reference because the value's
 * codec is {@linkplain #codec(Codec, Function) marked} with a kind: whenever the core stores a document, it decodes the
 * content with the type's codec, encodes the value again and records each marked value the encoding holds, with the
 * kind, the target's id and where in the document it sits. No module writes an extractor. The index answers "where
 * is this used", keeps a file that documents use from being deleted by accident, and warns when a file such a
 * document shows changes its size. A module declares its own kinds with
 * {@link ModuleSpec#referenceKind(ReferenceKind)}.
 *
 * <h2>Kinds</h2>
 * <ul>
 *   <li>{@link #ASSET} is the core's kind for files of the project's tree. Modules do not mark files themselves; they
 *       put an {@link AssetRef} into their records, whose codec carries the kind.</li>
 *   <li>{@link #DOCUMENT} is the core's kind for other documents of the project, such as the tileset a map uses; a
 *       record holds a {@link DocumentRef}.</li>
 *   <li>{@link #OWNER} is the core's mark for the id of a document that a part of this one belongs to, such as the
 *       character whose name a row of a table holds. It names a document and is no use of it.</li>
 *   <li>A module that defines things other documents point at declares a kind of its own with
 *       {@link #of(ModuleId, String, LocalizedText)}, whose id is the module id, a slash and the kind's name, such as
 *       {@code acme.maps/location}. Ids never clash between modules, and a later module only adds kinds.</li>
 * </ul>
 *
 * <h2>Usage</h2>
 * A module marks the codec of its own reference type, so every record that contains the type is indexed without
 * further work:
 * {@snippet lang=java id=referenceKind :
 * public record LocationRef(String map, String name) {
 *     public static final ReferenceKind LOCATION = ReferenceKind.of(ModuleId.of("acme.maps"), "location",
 *             LocalizedText.of("Location", Map.of("de", "Ort")));
 *     public static final Codec<LocationRef> CODEC = LOCATION.codec(
 *             RecordCodecs.derive(LocationRef.class), ref -> ref.map() + "#" + ref.name());
 * }
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A kind's name starts with a lower-case ASCII letter, continues with lower-case letters, digits and single
 *       hyphens between them, and has at most {@value #MAX_NAME_LENGTH} characters.</li>
 *   <li>A target id is not blank and has at most {@value #MAX_TARGET_LENGTH} characters; a marked codec refuses to
 *       decode a value whose target id breaks this rule.</li>
 *   <li>Two kinds are equal when their ids are equal; the label takes no part.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AssetRef
 * @see References
 */
public final class ReferenceKind {

    /**
     * The maximum number of characters of a kind's name.
     */
    public static final int MAX_NAME_LENGTH = 32;

    /**
     * The maximum number of characters of a target id.
     */
    public static final int MAX_TARGET_LENGTH = 255;

    /**
     * The kind of references to files of the project's tree, with the id {@code asset}.
     *
     * <p>The target id of such a reference is the file's id as text; {@link AssetRef} carries this kind.
     */
    public static final ReferenceKind ASSET = new ReferenceKind(null, "asset",
            LocalizedText.of("File", Map.of("de", "Datei", "ja", "ファイル")));

    /**
     * The kind of references to documents of the project, with the id {@code document}.
     *
     * <p>The target id of such a reference is the document's id; {@link DocumentRef} carries this kind. When an archive
     * import gives a document a new id, every such reference to it is pointed at the new id.
     */
    public static final ReferenceKind DOCUMENT = new ReferenceKind(null, "document",
            LocalizedText.of("Document", Map.of("de", "Dokument", "ja", "ドキュメント")));

    /**
     * The mark of the id of a document that a part of this one belongs to, with the id {@code owner}: the character
     * whose name a row of a translation table holds, or the enemy a sound bank keeps barks for.
     *
     * <p>Such an id follows its document like every reference: when an archive import gives the owner a new id, the
     * id is replaced. It is no use of the owner, though, since the part is there for the owner and not the other way
     * round: it is not indexed, so the document does not appear under "used in" of the owner, does not keep it from
     * being deleted and is no broken reference once the owner is gone. How the part follows its owner into the trash
     * and back is the type's {@link de.splatgames.parison.module.api.document.write.OwnerFollower}.
     *
     * <p>Mark the codec of the id itself:
     * <pre>{@code
     * Codec<String> owner = ReferenceKind.OWNER.codec(Codecs.STRING, id -> id);
     * }</pre>
     */
    public static final ReferenceKind OWNER = new ReferenceKind(null, "owner",
            LocalizedText.of("Owner", Map.of("de", "Besitzer", "ja", "所有者")));

    /**
     * The module that declares the kind, or {@code null} for a kind of the core.
     */
    @Nullable
    private final ModuleId owner;

    /**
     * Separates the document id from the element id in a target id of a kind with target types.
     */
    public static final char ELEMENT_SEPARATOR = '#';

    /**
     * The id: the owner's id, a slash and the name, or the bare name for a kind of the core.
     */
    @NotNull
    private final String id;

    /**
     * The name people read for a target of the kind.
     */
    @NotNull
    private final LocalizedText label;

    /**
     * The document types whose documents hold the targets, or empty if the targets are not documents' elements.
     */
    @NotNull
    private final List<DocumentType<?>> targetTypes;

    /**
     * Per target type, the function that lists the element ids a document of the type holds; a type without one is
     * checked for the document alone.
     */
    @NotNull
    @Unmodifiable
    private final Map<DocumentType<?>, Function<Object, ? extends Collection<String>>> elements;

    /**
     * Creates a kind whose targets are not tied to document types.
     *
     * @param owner the module that declares it, or {@code null} for the core
     * @param name  the checked name
     * @param label the name people read
     */
    private ReferenceKind(@Nullable final ModuleId owner,
                          @NotNull final String name,
                          @NotNull final LocalizedText label) {
        this.owner = owner;
        this.id = owner == null ? name : owner.value() + "/" + name;
        this.label = label;
        this.targetTypes = List.of();
        this.elements = Map.of();
    }

    /**
     * Creates a copy of a kind with other target types and element lists.
     *
     * @param kind        the kind
     * @param targetTypes the target types
     * @param elements    the element lists, each of a type among {@code targetTypes}
     */
    private ReferenceKind(@NotNull final ReferenceKind kind,
                          @NotNull final List<DocumentType<?>> targetTypes,
                          @NotNull final Map<DocumentType<?>, Function<Object, ? extends Collection<String>>>
                                  elements) {
        this.owner = kind.owner;
        this.id = kind.id;
        this.label = kind.label;
        this.targetTypes = targetTypes;
        this.elements = Collections.unmodifiableMap(new LinkedHashMap<>(elements));
    }

    /**
     * Returns this kind with its targets declared as documents of the given types, or elements inside them.
     *
     * <p>A target id is then a document id, optionally followed by {@value #ELEMENT_SEPARATOR} and the id of an element
     * inside the document, such as {@code 3f2a...#guard_tom} for a character in a cast document. With this
     * declaration the core can follow the reference: it re-points it when the document is copied or imported, lists
     * the referring documents under "used in" of the target document, and warns before the target document is
     * deleted. {@link #documentOf(String)} and {@link #elementOf(String)} split such an id.
     *
     * <p>The copy is equal to this kind: equality and the index use the id alone. Element lists declared with
     * {@link #elements(DocumentType, Function)} stay for the types that remain targets.
     *
     * @param types the document types whose documents hold the targets; each once
     * @return a copy of this kind with the target types
     * @throws NullPointerException     if {@code types} or a type is {@code null}
     * @throws IllegalArgumentException if no type is given or a type repeats
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> new")
    public ReferenceKind targets(@NotNull final DocumentType<?>... types) {
        final List<DocumentType<?>> list = List.of(Objects.requireNonNull(types, "types"));
        if (list.isEmpty()) {
            throw new IllegalArgumentException("The reference kind " + this.id + " names no target type");
        }
        if (new HashSet<>(list).size() != list.size()) {
            throw new IllegalArgumentException("The reference kind " + this.id + " names a target type twice");
        }
        final Map<DocumentType<?>, Function<Object, ? extends Collection<String>>> kept = new LinkedHashMap<>();
        this.elements.forEach((type, ids) -> {
            if (list.contains(type)) {
                kept.put(type, ids);
            }
        });
        return new ReferenceKind(this, list, kept);
    }

    /**
     * Returns this kind with the element ids of one target type declared, so the core can tell a reference to an
     * element that no longer exists from one that still holds.
     *
     * <p>Parison reports every reference whose target document is missing or in the trash as a problem of the
     * referring document. With this declaration it also reports a target id {@code <document>#<element>} whose element
     * the target document does not hold, such as a plan id that was removed from a character. The function receives the
     * stored content of the target document and returns the ids of its elements; it must be fast and free of side
     * effects, because Parison calls it whenever it answers which references are broken. A function that throws is
     * treated as if the kind declared no elements for the type: only the document is checked.
     *
     * {@snippet lang=java :
     * public static final ReferenceKind PLAN = ReferenceKind.of(ModuleId.of("acme.cast"), "plan",
     *                 LocalizedText.of("Plan"))
     *         .targets(CHARACTER)
     *         .elements(CHARACTER, character -> character.plans().stream().map(Plan::id).toList());
     * }
     *
     * <p>The copy is equal to this kind: equality and the index use the id alone.
     *
     * @param type the target type, one of {@link #targetTypes()}, declared once
     * @param ids  lists the element ids a document of the type holds
     * @param <T>  the content type of the documents
     * @return a copy of this kind with the element list
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is not a target type of the kind or already has an element list
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _ -> new")
    @SuppressWarnings("unchecked")
    public <T> ReferenceKind elements(@NotNull final DocumentType<T> type,
                                      @NotNull final Function<? super T, ? extends Collection<String>> ids) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(ids, "ids");
        if (!this.targetTypes.contains(type)) {
            throw new IllegalArgumentException("The reference kind " + this.id + " does not target " + type.id()
                    + "; declare it with targets(...) first");
        }
        if (this.elements.containsKey(type)) {
            throw new IllegalArgumentException("The reference kind " + this.id + " lists the elements of " + type.id()
                    + " twice");
        }
        final Map<DocumentType<?>, Function<Object, ? extends Collection<String>>> all =
                new LinkedHashMap<>(this.elements);
        all.put(type, (Function<Object, ? extends Collection<String>>) (Function<?, ?>) ids);
        return new ReferenceKind(this, this.targetTypes, all);
    }

    /**
     * Returns the element ids a target document holds, as the kind declares them for its type.
     *
     * @param type    the target document's type
     * @param content the target document's content
     * @param <T>     the content type
     * @return the element ids, or empty if the kind declares no element list for the type
     * @throws NullPointerException if an argument is {@code null}, or the declared function returns {@code null} or
     *                              a {@code null} id
     * @throws RuntimeException     what the declared function throws
     * @see #elements(DocumentType, Function)
     * @since 0.1.0
     */
    @NotNull
    public <T> Optional<Set<String>> elementIds(@NotNull final DocumentType<T> type, @NotNull final T content) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(content, "content");
        final Function<Object, ? extends Collection<String>> ids = this.elements.get(type);
        if (ids == null) {
            return Optional.empty();
        }
        final Collection<String> listed = Objects.requireNonNull(ids.apply(content), "element ids");
        final Set<String> copied = new LinkedHashSet<>();
        for (final String id : listed) {
            copied.add(Objects.requireNonNull(id, "element id"));
        }
        return Optional.of(Collections.unmodifiableSet(copied));
    }

    /**
     * Tells whether the kind declares an element list for a target type.
     *
     * @param type the type
     * @return {@code true} if {@link #elements(DocumentType, Function)} declared one
     * @throws NullPointerException if {@code type} is {@code null}
     * @since 0.1.0
     */
    public boolean listsElements(@NotNull final DocumentType<?> type) {
        return this.elements.containsKey(Objects.requireNonNull(type, "type"));
    }

    /**
     * Returns the document types whose documents hold the targets of the kind.
     *
     * @return the types in declaration order; empty if the targets are not tied to documents
     * @see #targets(DocumentType[])
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public List<DocumentType<?>> targetTypes() {
        return this.targetTypes;
    }

    /**
     * Returns the document id of a target id of a kind with target types.
     *
     * @param target the target id, a document id optionally followed by {@value #ELEMENT_SEPARATOR} and an element id
     * @return the part before the first separator, or the whole id if it has none
     * @throws NullPointerException if {@code target} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    public static String documentOf(@NotNull final String target) {
        final int separator = Objects.requireNonNull(target, "target").indexOf(ELEMENT_SEPARATOR);
        return separator < 0 ? target : target.substring(0, separator);
    }

    /**
     * Returns the element id of a target id of a kind with target types.
     *
     * @param target the target id, a document id optionally followed by {@value #ELEMENT_SEPARATOR} and an element id
     * @return the part after the first separator, or empty if the id names a whole document
     * @throws NullPointerException if {@code target} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    public static Optional<String> elementOf(@NotNull final String target) {
        final int separator = Objects.requireNonNull(target, "target").indexOf(ELEMENT_SEPARATOR);
        return separator < 0 ? Optional.empty() : Optional.of(target.substring(separator + 1));
    }

    /**
     * Returns a kind a module declares for the things it defines.
     *
     * @param owner the module that defines the targets
     * @param name  the kind's name inside the module, such as {@code location}
     * @param label what people call a target of the kind, such as "Location", with its translations
     * @return the kind, with the id {@code <owner>/<name>}
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} breaks the rules described on {@link ReferenceKind}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ReferenceKind of(@NotNull final ModuleId owner,
                                   @NotNull final String name,
                                   @NotNull final LocalizedText label) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(label, "label");
        final String problem = nameProblem(name);
        if (problem != null) {
            throw new IllegalArgumentException("Invalid reference kind name \"" + name + "\": " + problem);
        }
        return new ReferenceKind(owner, name, label);
    }

    /**
     * Returns the kind's id, which the index stores with every reference.
     *
     * @return {@code asset} for {@link #ASSET}, else the owner's id, a slash and the name
     */
    @NotNull
    @Contract(pure = true)
    public String id() {
        return this.id;
    }

    /**
     * Returns the module that declares the kind.
     *
     * @return the module; empty for a kind of the core
     */
    @NotNull
    @Contract(pure = true)
    public Optional<ModuleId> owner() {
        return Optional.ofNullable(this.owner);
    }

    /**
     * Returns what people call a target of the kind.
     *
     * @return the label with its translations
     */
    @NotNull
    @Contract(pure = true)
    public LocalizedText label() {
        return this.label;
    }

    /**
     * Marks a codec so that every value it encodes counts as a reference of this kind.
     *
     * <p>The returned codec encodes and decodes exactly as {@code codec} does. While the core
     * {@linkplain References#find(Codec, tools.jackson.databind.JsonNode) looks for references}, each value it encodes
     * into the content's encoding is recorded with the target id {@code target} gives for it; at every other time
     * marking costs one call of {@code target} per decoded value, which checks the id.
     *
     * @param <A>    the value type
     * @param codec  the codec of the reference value
     * @param target gives the id of the thing a value points at; it must not return {@code null}
     * @return the marked codec
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public <A> Codec<A> codec(@NotNull final Codec<A> codec, @NotNull final Function<? super A, String> target) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(target, "target");
        return new MarkedCodec<>(this, codec, target, value -> null);
    }

    /**
     * Describes the first rule a text breaks as a kind's name.
     *
     * @param name the text
     * @return the problem as a phrase, or {@code null} if the text is a valid name
     */
    @Nullable
    static String nameProblem(@NotNull final String name) {
        if (name.isEmpty()) {
            return "a name is not empty";
        }
        if (name.length() > MAX_NAME_LENGTH) {
            return "a name has at most " + MAX_NAME_LENGTH + " characters";
        }
        if (name.charAt(0) < 'a' || name.charAt(0) > 'z') {
            return "a name starts with a lower-case letter a-z";
        }
        if (name.endsWith("-") || name.contains("--")) {
            return "a hyphen stands only between letters or digits";
        }
        for (int index = 0; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (!(character >= 'a' && character <= 'z') && !(character >= '0' && character <= '9')
                    && character != '-') {
                return "a name holds only lower-case letters a-z, digits and hyphens";
            }
        }
        return null;
    }

    /**
     * Describes the first rule a text breaks as a target id.
     *
     * @param target the text, or {@code null}
     * @return the problem as a phrase, or {@code null} if the text is a valid target id
     */
    @Nullable
    static String targetProblem(@Nullable final String target) {
        if (target == null || target.isBlank()) {
            return "a reference names its target";
        }
        if (target.length() > MAX_TARGET_LENGTH) {
            return "a target id has at most " + MAX_TARGET_LENGTH + " characters";
        }
        return null;
    }

    /**
     * Compares kinds by id.
     *
     * @param other the other object
     * @return {@code true} if {@code other} is a kind with the same id
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ReferenceKind kind && kind.id.equals(this.id);
    }

    /**
     * Returns the hash code of the id.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return this.id.hashCode();
    }

    /**
     * Describes the kind by its id.
     *
     * @return for example {@code ReferenceKind[acme.maps/location]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ReferenceKind[" + this.id + "]";
    }
}
