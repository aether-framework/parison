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

import de.splatgames.parison.module.api.fixture.Plot;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An applier context in which one document is a {@link Plot} stored in parts and the rest are stored whole.
 *
 * @param plot   the document stored in parts
 * @param prefix the prefix of the names of created documents
 * @author Erik Pförtner
 * @since 0.1.0
 */
record PartedContext(@NotNull DocumentRef plot, @NotNull String prefix) implements JsonEditApplier.Context {

    /**
     * Returns the plot's parts for the plot.
     *
     * @param document the document
     * @return {@link Plot#PARTS} for the plot, {@code null} otherwise
     */
    @Nullable
    @Override
    public DocumentParts<?, ?> parts(@NotNull final DocumentRef document) {
        return document.equals(this.plot) ? Plot.PARTS : null;
    }

    /**
     * Names a created document by the prefix and its place in the call.
     *
     * @param creation the creation
     * @param index    the number of creations so far, from 1
     * @return the reference
     */
    @NotNull
    @Override
    public DocumentRef created(@NotNull final Edit.DocumentEdit creation, final int index) {
        return DocumentRef.of(this.prefix + index);
    }
}
