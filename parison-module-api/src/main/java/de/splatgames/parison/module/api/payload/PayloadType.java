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

package de.splatgames.parison.module.api.payload;

import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A kind of data one module keeps inside another module's documents, such as the properties a characters module
 * gives an object on a map: identified by the contributing module and a name, versioned and migrated by that module.
 *
 * <p>The contributing module declares the type with its data version and fixes in its own
 * {@link ParisonModule#define(ModuleSpec) define}, through {@link ModuleSpec#payload(PayloadType,
 * de.splatgames.aether.datafixers.api.DataVersion, de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap)};
 * the host stores every payload as a {@link ContributedPayload}.
 *
 * <h2>Names</h2>
 * The name follows the rules of a {@link DocumentType} name and is unique within the module; the id is
 * {@code <module>:<name>}, for example {@code acme.npc:spot}. Like a document type, a published payload type keeps its
 * id forever, since it is written into other modules' documents.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param module the module that contributes and migrates the data
 * @param name   the name within the module
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContributedPayload
 * @see PayloadDefinition
 */
public record PayloadType(@NotNull ModuleId module, @NotNull String name) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code name} breaks the rules of a document type name
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PayloadType {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        if (!isValidName(name)) {
            throw new IllegalArgumentException("Invalid payload type name \"" + name + "\": use 1 to "
                    + DocumentType.MAX_NAME_LENGTH + " lower-case letters a-z, digits and single inner hyphens, "
                    + "starting with a letter");
        }
    }

    /**
     * Returns the payload type of a module.
     *
     * @param module the module that contributes and migrates the data
     * @param name   the name within the module, for example {@code spot}
     * @return the type
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} breaks the rules of a document type name
     */
    @NotNull
    @Contract("_, _ -> new")
    public static PayloadType of(@NotNull final ModuleId module, @NotNull final String name) {
        return new PayloadType(module, name);
    }

    /**
     * Reads a payload type from its id.
     *
     * @param id the id, for example {@code acme.npc:spot}
     * @return the type, or {@code null} if the text is not a payload type id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    public static PayloadType parse(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        final int colon = id.indexOf(':');
        if (colon < 0 || id.indexOf(':', colon + 1) >= 0 || !ModuleId.isValid(id.substring(0, colon))) {
            return null;
        }
        final String name = id.substring(colon + 1);
        if (!isValidName(name)) {
            return null;
        }
        return new PayloadType(ModuleId.of(id.substring(0, colon)), name);
    }

    /**
     * Returns the id of the type.
     *
     * @return {@code <module>:<name>}, for example {@code acme.npc:spot}
     */
    @NotNull
    public String id() {
        return this.module.value() + ":" + this.name;
    }

    /**
     * Returns the type reference the contributing module registers its fixes under.
     *
     * @return a type reference whose id is {@link #id()}
     */
    @NotNull
    public TypeReference typeReference() {
        return new TypeReference(this.id());
    }

    /**
     * Returns the id.
     *
     * @return the same text as {@link #id()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id();
    }

    /**
     * Tells whether a text is a valid payload type name, by the rules of a document type name.
     *
     * @param name the text
     * @return {@code true} for names such as {@code spot}
     */
    private static boolean isValidName(@NotNull final String name) {
        try {
            DocumentType.of(ModuleId.of("parison.check"), name, Object.class);
            return true;
        } catch (final IllegalArgumentException invalid) {
            return false;
        }
    }
}
