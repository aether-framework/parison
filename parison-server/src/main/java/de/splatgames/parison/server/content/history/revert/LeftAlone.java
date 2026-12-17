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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.server.content.document.patch.ChangedBy;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One change of the agent an undo leaves, because someone changed the place since or because undoing it would refer to
 * a document that was deleted since.
 *
 * @param part   the part the place is in, or {@code null} for a whole document
 * @param path   the place, in the document's content or, with a part, in the part's content
 * @param reason why it stays
 * @param by     who changed it since; for {@link Reason#DOCUMENT_DELETED} who deleted that document, which can be the
 *               agent itself
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentRevert
 */
public record LeftAlone(@Nullable PartKey part, @NotNull DocumentPath path, @NotNull Reason reason,
                        @NotNull ChangedBy by) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code path}, {@code reason} or {@code by} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LeftAlone {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(by, "by");
    }

    /**
     * Why an undo leaves a place.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Reason {

        /**
         * Someone changed the place since.
         */
        CHANGED_SINCE,

        /**
         * Nobody changed the place: the value to put back belongs to a reference to a document that was deleted since.
         */
        DOCUMENT_DELETED
    }
}
