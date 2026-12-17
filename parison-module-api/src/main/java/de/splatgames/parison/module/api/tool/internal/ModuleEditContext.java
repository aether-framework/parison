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

package de.splatgames.parison.module.api.tool.internal;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The context in which a module's tool edits are applied: the module's own declarations say which documents are
 * stored in parts, the host says which type each document has and how a created document is named.
 *
 * <p>The server and the module test kit both build their {@link JsonEditApplier} with this context, so a tool's edits
 * meet the same parts, stamps and rules in a test as on the server.
 *
 * <p>Instances are immutable and thread-safe as far as the functions they hold are.
 *
 * @param module  the module that offers the tool
 * @param typeOf  the type of a document, or {@code null} if the document is unknown to the host
 * @param created names a document the call creates, from the creation and its place in the call
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record ModuleEditContext(@NotNull ModuleDefinition module,
                                @NotNull Function<? super DocumentRef, ? extends DocumentType<?>> typeOf,
                                @NotNull BiFunction<? super Edit.DocumentEdit, Integer, DocumentRef> created)
        implements JsonEditApplier.Context {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleEditContext {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(typeOf, "typeOf");
        Objects.requireNonNull(created, "created");
    }

    /**
     * Returns a context whose created documents are given stable ids that count up, as in the module test kit.
     *
     * @param module the module that offers the tool
     * @param typeOf the type of a document, or {@code null} if the document is unknown
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ModuleEditContext of(@NotNull final ModuleDefinition module,
                                       @NotNull final Function<? super DocumentRef, ? extends DocumentType<?>> typeOf) {
        return new ModuleEditContext(module, typeOf, JsonEditApplier.WHOLE::created);
    }

    /**
     * Returns the parts of a document's type, if the module declares the type stored in parts.
     *
     * @param document the document
     * @return the declaration of parts, or {@code null} if the document is stored whole, unknown, or of a type the
     *         module does not declare
     */
    @Nullable
    @Override
    public DocumentParts<?, ?> parts(@NotNull final DocumentRef document) {
        final DocumentType<?> type = this.typeOf.apply(document);
        if (type == null) {
            return null;
        }
        return this.module.document(type).map(DocumentDefinition::parts).orElse(null);
    }

    /**
     * Names a created document.
     *
     * @param creation the creation
     * @param index    the number of creations so far, from 1
     * @return the reference the host gives it
     */
    @NotNull
    @Override
    public DocumentRef created(@NotNull final Edit.DocumentEdit creation, final int index) {
        return Objects.requireNonNull(this.created.apply(creation, index), "created");
    }
}
