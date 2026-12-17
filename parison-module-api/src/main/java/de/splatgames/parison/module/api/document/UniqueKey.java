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

import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A key that must be unique across all documents of a type in a project, declared with
 * {@link DocumentSpec#uniqueKeys(String, Function)}.
 *
 * <p>The function returns the keys one document holds, such as the export keys of its characters; Parison keeps no
 * two documents of the type in a project holding the same key under the same name. Keys are compared exactly, as
 * strings; a module that wants keys to differ by more than case returns them normalized.
 *
 * <p>A key may be shared with other types of the same module, declared with
 * {@link DocumentSpec#uniqueKeys(String, Function, Set)}: then no two documents of any of the types hold the same key
 * under the name, as characters and archetypes that games tell apart by one export key. Every type of the group
 * declares the key under the same name, shared with the same group.
 *
 * <p>Instances are immutable and thread-safe as far as the function is.
 *
 * @param <T>        the Java type of the document content
 * @param name       the name of the key, unique within the type: 1 to {@value #MAX_NAME_LENGTH} characters, a
 *                   lower-case letter, then lower-case letters, digits and underscores, stable across releases
 * @param keys       returns the keys a document holds; called from any thread, it only reads and never returns
 *                   {@code null}
 * @param sharedWith the other types of the module whose documents the key is unique across as well; empty for a key
 *                   unique within the type alone
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record UniqueKey<T>(@NotNull String name,
                           @NotNull Function<? super T, ? extends Collection<String>> keys,
                           @NotNull @Unmodifiable Set<DocumentType<?>> sharedWith) {

    /**
     * The most characters of a key's name.
     */
    public static final int MAX_NAME_LENGTH = 48;

    /**
     * The form of a key's name.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or a type in {@code sharedWith} is {@code null}
     * @throws IllegalArgumentException if the name breaks the rules
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UniqueKey {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(keys, "keys");
        sharedWith = Set.copyOf(sharedWith);
        if (name.length() > MAX_NAME_LENGTH || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid unique key name \"" + name + "\": use 1 to " + MAX_NAME_LENGTH
                    + " characters, a lower-case letter, then lower-case letters, digits and underscores");
        }
    }

    /**
     * Creates a key unique within its type alone.
     *
     * @param name the name of the key
     * @param keys returns the keys a document holds
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the name breaks the rules
     */
    public UniqueKey(@NotNull final String name,
                     @NotNull final Function<? super T, ? extends Collection<String>> keys) {
        this(name, keys, Set.of());
    }
}
