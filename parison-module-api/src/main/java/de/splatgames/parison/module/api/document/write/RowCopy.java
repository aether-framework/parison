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
package de.splatgames.parison.module.api.document.write;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A row one document keeps for a leaving document, to be copied for a document that stays, as a {@link LettingGo}
 * rule asks for.
 *
 * <p>The document that keeps the row makes the copy with {@link OwnerFollower#copy}: everything the row holds, every
 * language of a text included, under a new id and for the new owner.
 *
 * @param holder   the document that keeps the row, such as a translation table
 * @param row      the id of the row to copy
 * @param copy     the id of the new row, which the released content refers to; make it with
 *                 {@link de.splatgames.parison.module.api.StableIds#next()}
 * @param owner    the document the new row belongs to
 * @param module   the module of that document
 * @param ownerKey the key of that document, such as {@code mira}, from which the holder may name the new row
 * @param slot     the place of the document the row is for, such as {@code name}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record RowCopy(@NotNull DocumentRef holder,
                      @NotNull String row,
                      @NotNull String copy,
                      @NotNull DocumentRef owner,
                      @NotNull ModuleId module,
                      @NotNull String ownerKey,
                      @NotNull String slot) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code copy} is {@code row}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RowCopy {
        Objects.requireNonNull(holder, "holder");
        Objects.requireNonNull(row, "row");
        Objects.requireNonNull(copy, "copy");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(ownerKey, "ownerKey");
        Objects.requireNonNull(slot, "slot");
        if (copy.equals(row)) {
            throw new IllegalArgumentException("A copied row needs an id of its own, not the one of the row " + row);
        }
    }
}
