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

package de.splatgames.parison.module.api.parts;

import de.splatgames.parison.module.api.parts.object.ObjectStamp;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What an {@link ObjectStamp} returns: the document's head after a creation and the object to store.
 *
 * <p>Instances are immutable and thread-safe as far as the head and the object are.
 *
 * @param <H>    the Java type of the head
 * @param <O>    the Java type of the object
 * @param head   the head to store; the one the stamp received to leave it as it is
 * @param object the object to store
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ObjectStamp
 */
public record Stamped<H, O>(@NotNull H head, @NotNull O object) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if {@code head} or {@code object} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Stamped {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(object, "object");
    }
}
