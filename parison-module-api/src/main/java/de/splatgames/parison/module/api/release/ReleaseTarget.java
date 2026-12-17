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

package de.splatgames.parison.module.api.release;

import de.splatgames.parison.module.api.ParisonPlace;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Where the "Show me" of a release entry takes a person: the area of one of its module's document types, one of its
 * module's places, or one of Parison's own places.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind what the name names
 * @param name the name of the document type within its module, the name of the module's place, or the
 *             {@linkplain ParisonPlace#placeName() name} of Parison's place
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseEntrySpec#opens(DocumentType)
 * @see ReleaseEntrySpec#opensPlace(String)
 * @see ReleaseEntrySpec#opens(ParisonPlace)
 */
public record ReleaseTarget(@NotNull Kind kind, @NotNull String name) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReleaseTarget {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
    }

    /**
     * What a target names.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * The area of a document type of the entry's module.
         */
        DOCUMENT_TYPE,

        /**
         * A place of the entry's module: a page its browser code declares.
         */
        PLACE,

        /**
         * One of Parison's own places, the same for every module and for Parison's own notes; the name is a
         * {@link ParisonPlace#placeName()}.
         */
        PARISON_PLACE
    }
}
