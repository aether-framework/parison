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

package de.splatgames.parison.module.api.document;

import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.internal.IdSyntax;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Names one kind of document a module stores, such as the quest log of {@code acme.quests}, together with
 * the Java type that holds its content.
 *
 * <p>A project holds documents; every document has exactly one type. The type's {@linkplain #id() id} identifies it
 * everywhere: in the module manifest, in project archives, in the data versions of stored documents and as the
 * {@linkplain #typeReference() type reference} the module's data fixes are registered under. A module declares each
 * type once as a constant and passes it to {@link ModuleSpec#document(DocumentType)}.
 *
 * <h2>Names</h2>
 * The name is unique within its module and follows the segment rules of {@link ModuleId}: it starts with a lower-case
 * ASCII letter and continues with lower-case letters, digits and single inner hyphens, at most
 * {@value #MAX_NAME_LENGTH} characters, without dots. The id is {@code <module>:<name>}, for example
 * {@code acme.quests:log}. Like a module id, a published name never changes.
 *
 * <h2>Equality and thread safety</h2>
 * Two document types are equal when their module, name and value type are equal. Instances are immutable and
 * thread-safe.
 *
 * @param <T>       the Java type of the document content
 * @param module    the module that owns the type
 * @param name      the name within the module, for example {@code table}
 * @param valueType the Java type of the document content, usually a record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleSpec#document(DocumentType)
 */
public record DocumentType<T>(@NotNull ModuleId module, @NotNull String name, @NotNull Class<T> valueType) {

    /**
     * The maximum number of characters of a document type name.
     */
    public static final int MAX_NAME_LENGTH = 64;

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the rules described on {@link DocumentType}; the
     *                                  message names the violation
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentType {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(valueType, "valueType");
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Invalid document type name \"" + name + "\": the name is "
                    + name.length() + " characters long, the maximum is " + MAX_NAME_LENGTH);
        }
        if (!IdSyntax.isValidSegment(name)) {
            throw new IllegalArgumentException("Invalid document type name \"" + name + "\": use lower-case letters "
                    + "a-z, digits and single inner hyphens, starting with a letter");
        }
    }

    /**
     * Returns the document type with the given module, name and content type.
     *
     * @param <T>       the Java type of the document content
     * @param module    the module that owns the type
     * @param name      the name within the module
     * @param valueType the Java type of the document content
     * @return the document type
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the rules described on {@link DocumentType}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <T> DocumentType<T> of(@NotNull final ModuleId module,
                                         @NotNull final String name,
                                         @NotNull final Class<T> valueType) {
        return new DocumentType<>(module, name, valueType);
    }

    /**
     * Returns the id of the type, {@code <module>:<name>}.
     *
     * @return the id, for example {@code acme.quests:log}
     */
    @NotNull
    @Contract(pure = true)
    public String id() {
        return this.module.value() + ":" + this.name;
    }

    /**
     * Returns the Aether Datafixers type reference of the type, the key its data fixes are registered under.
     *
     * @return a type reference whose id is {@link #id()}
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public TypeReference typeReference() {
        return new TypeReference(this.id());
    }

    /**
     * Returns the id of the type.
     *
     * @return the same text as {@link #id()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id();
    }
}
