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

package de.splatgames.parison.module.api.format;

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Thrown by {@link DocumentFormat#write(Object, FormatContext)} when the format finds out only while writing that it
 * cannot write the document, with the {@link FormatRefusal} that says why.
 *
 * <p>Parison leaves the format's files out of the export, shows the refusal's reason in the export's result and
 * writes it to the server log; the export completes. Unlike any other exception from a format, a refusal is not
 * reported as a failure of the module. Where the content alone tells, a format answers
 * {@link DocumentFormat#refusal(Object)} instead, so people read the reason before they export.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormatRefusal
 */
public final class FormatRefusedException extends RuntimeException {

    /**
     * The serialization version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Why the format cannot write the document.
     */
    @NotNull
    private final transient FormatRefusal refusal;

    /**
     * Creates the exception of a refusal; its message is the reason in the module's own language.
     *
     * @param refusal why the format cannot write the document
     * @throws NullPointerException if {@code refusal} is {@code null}
     */
    public FormatRefusedException(@NotNull final FormatRefusal refusal) {
        super(Objects.requireNonNull(refusal, "refusal").reason().text());
        this.refusal = refusal;
    }

    /**
     * Returns the refusal.
     *
     * @return why the format cannot write the document, and what to choose instead
     */
    @NotNull
    public FormatRefusal refusal() {
        return this.refusal;
    }
}
