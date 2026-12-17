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
package de.splatgames.parison.module.api.action;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One text an agent writes into a document: the source-language text of one of the document's text slots, as the
 * generic text tool received it.
 *
 * <p>A module turns it into the input of the action its editor writes texts with, through the function it gives
 * {@link ActionSpec#writesTexts(de.splatgames.parison.module.api.document.DocumentType, TextSlots,
 * java.util.function.Function)},
 * so an agent's text takes the same path as a person's: the same owned translation row, the same conflict check
 * and the same links in the document.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param document the id of the document that owns the text
 * @param slot     the slot within the document, as the module names its slots, for example {@code name} or
 *                 {@code n.4}
 * @param text     the new text; empty clears it
 * @param shown    the text the agent read before, which the action compares with what is stored to detect a change
 *                 made in between; empty if the slot had no text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DocumentText(@NotNull String document, @NotNull String slot, @NotNull String text,
                           @NotNull String shown) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentText {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(shown, "shown");
    }
}
