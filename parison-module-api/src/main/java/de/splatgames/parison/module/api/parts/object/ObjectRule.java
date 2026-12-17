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

package de.splatgames.parison.module.api.parts.object;

import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.grid.GridRule;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Decides whether a live edit of an object may be applied, given the document's head: whether the layer exists, the
 * object lies inside the bounds and its values are valid.
 *
 * <p>Parison has already checked that the person may change the document, that the object decodes with the kind's
 * codec, and that its anchor is a valid position. The rule adds what only the module knows:
 * {@snippet lang=java id=objectRule :
 * final ObjectRule<SceneHead, Pin> rule = (head, edit) ->
 *         edit.after() == null || edit.after().name().length() <= 40
 *                 ? Optional.empty() : Optional.of("name-too-long");
 * }
 *
 * <p>The contract of {@link GridRule} holds alike: pure, fast, without state, and a reason of lower-case words joined
 * by hyphens.
 *
 * @param <H> the Java type of the document's head
 * @param <O> the Java type of the objects
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentParts#withObjects(PartKind, ObjectRule)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface ObjectRule<H, O extends Anchored> {

    /**
     * Checks one edit.
     *
     * @param head the document's head, in the current data version
     * @param edit the edit
     * @return empty to accept, or the reason to reject
     */
    @NotNull
    Optional<String> check(@NotNull final H head, @NotNull final ObjectEdit<O> edit);
}
