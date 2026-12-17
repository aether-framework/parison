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

package de.splatgames.parison.module.api.parts.grid;

import de.splatgames.parison.module.api.parts.DocumentParts;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Decides whether a live edit of a grid may be applied, given the document's head: whether the layer exists, the
 * cells lie inside the bounds and the values are valid.
 *
 * <p>Parison has already checked that the person may change the document, that the payload is well formed, and that
 * the cells lie within {@link Grid#MAX_COORDINATE}. The rule adds what only the module knows:
 * {@snippet lang=java id=gridRule :
 * final GridRule<SceneHead> rule = (head, edit) -> {
 *     if (!edit.layer().equals("ground")) {
 *         return Optional.of("unknown-layer");
 *     }
 *     return edit.within(0, 0, head.width(), head.height()) ? Optional.empty() : Optional.of("out-of-bounds");
 * };
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The rule is a pure function of its arguments, fast, and without I/O: it runs for every slice of a stroke,
 *       while the document's live stream waits for it.</li>
 *   <li>It returns empty to accept the edit, or a reason of lower-case words joined by hyphens, at most 64
 *       characters, which the sender's client receives; another form of reason, and a rule that throws, rejects the
 *       edit as {@code refused}.</li>
 *   <li>Parison calls it on any thread, so it holds no mutable state.</li>
 * </ul>
 *
 * @param <H> the Java type of the document's head
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentParts#withGrid(PartKind, GridRule)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface GridRule<H> {

    /**
     * Checks one edit.
     *
     * @param head the document's head, in the current data version
     * @param edit the edit
     * @return empty to accept, or the reason to reject
     */
    @NotNull
    Optional<String> check(@NotNull final H head, @NotNull final GridEdit edit);
}
