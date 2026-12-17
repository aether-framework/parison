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

package de.splatgames.parison.cutscene.api.scene;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * That a step lies inside another one: in an answer of a choice, a case of an "if", or a memory.
 *
 * <p>After the last step of an outcome the scene goes on with the step behind the one that holds it.
 *
 * @param step    the id of the step that holds it
 * @param outcome the id of the outcome, such as the answer's
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Inside(@NotNull String step, @NotNull String outcome) {

    /**
     * The codec: {@code {"step": "<step id>", "outcome": "<outcome id>"}}.
     */
    @NotNull
    public static final Codec<Inside> CODEC = RecordCodecs.derive(Inside.class);

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Inside {
        Objects.requireNonNull(step, "step");
        Objects.requireNonNull(outcome, "outcome");
    }
}
