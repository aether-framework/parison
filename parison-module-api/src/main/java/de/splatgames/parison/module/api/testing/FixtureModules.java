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
package de.splatgames.parison.module.api.testing;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The modules whose documents a run of a module's tool, prompt or resource reads: the module itself, and the modules
 * it depends on that its test names with {@link ModuleTester#reading(Class)}.
 *
 * <p>The server's calls read the same: the module's own types and those of the loaded modules it depends on. Only the
 * module's own documents may be changed.
 *
 * @param own  the module under test
 * @param read the modules it depends on whose documents its fixtures may hold
 * @author Erik Pförtner
 * @since 0.1.0
 */
record FixtureModules(@NotNull ModuleDefinition own, @NotNull @Unmodifiable List<ModuleDefinition> read) {

    /**
     * Validates the components and copies the list.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    FixtureModules {
        Objects.requireNonNull(own, "own");
        read = List.copyOf(read);
    }

    /**
     * Returns the modules of a module alone, which reads only its own documents.
     *
     * @param own the module
     * @return the modules
     */
    @NotNull
    static FixtureModules alone(@NotNull final ModuleDefinition own) {
        return new FixtureModules(own, List.of());
    }

    /**
     * Tells whether a run reads the documents of a module.
     *
     * @param module the module's id
     * @return {@code true} for the module itself and for the modules it reads
     */
    boolean reads(@NotNull final ModuleId module) {
        return this.own.id().equals(module) || this.read.stream().anyMatch(other -> other.id().equals(module));
    }

    /**
     * Finds the declaration of a document type of the module or of a module it reads.
     *
     * @param <T>  the content type
     * @param type the document type
     * @return the declaration, or empty if no module the run reads declares it
     */
    @NotNull
    <T> Optional<DocumentDefinition<T>> document(@NotNull final DocumentType<T> type) {
        Objects.requireNonNull(type, "type");
        if (this.own.id().equals(type.module())) {
            return this.own.document(type);
        }
        for (final ModuleDefinition other : this.read) {
            if (other.id().equals(type.module())) {
                return other.document(type);
            }
        }
        return Optional.empty();
    }

    /**
     * Checks that every fixture is of a type the run reads, as the server's calls hold no other documents.
     *
     * @param fixtures the fixture documents
     * @param what     what runs, such as {@code the resource core.glazz2d.world_files}, for the message
     * @throws AssertionError if a fixture is of a type neither the module nor a module it reads declares
     */
    void requireReadable(@NotNull final List<ProjectDocument<?>> fixtures, @NotNull final String what) {
        for (final ProjectDocument<?> fixture : fixtures) {
            if (this.document(fixture.type()).isEmpty()) {
                throw new AssertionError("The fixture " + fixture.id() + " is a " + fixture.type().id() + ", which "
                        + this.describe() + " does not declare; " + what + " sees only its own module's documents and "
                        + "those of the modules its test reads with ModuleTester.reading(...)");
            }
        }
    }

    /**
     * Names the modules for messages.
     *
     * @return for example {@code core.glazz2d} or {@code core.glazz2d (reading core.map)}
     */
    @NotNull
    String describe() {
        return this.read.isEmpty() ? this.own.id().value() : this.own.id().value() + " (reading "
                + String.join(", ", this.read.stream().map(other -> other.id().value()).toList()) + ")";
    }
}
