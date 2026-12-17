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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What to play.
 *
 * <p>Every question plays from the start again with everything that was picked so far, so a server keeps nothing
 * between two questions, and going back is a question with one pick less.
 *
 * @param dialog  the id of the conversation, to play it as it is stored
 * @param content the conversation as the person sees it, which counts instead of the stored one
 * @param from    the id of the node to start at instead of the first one
 * @param picks   what the person picked, in order
 * @param world   what to assume about the world when the conversation starts
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PlayRequest(@NotNull @ToolField("The id of the stored dialog") Optional<String> dialog,
                          @NotNull @ToolField("The dialog as it is on the screen") Optional<Sent> content,
                          @NotNull @ToolField("The node to start at") Optional<String> from,
                          @NotNull @Unmodifiable @ToolField("What was picked, in order") List<Pick> picks,
                          @NotNull @ToolField("What to assume about the world") Optional<Sent> world) {

    /**
     * Copies the picks.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PlayRequest {
        Objects.requireNonNull(dialog, "dialog");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(from, "from");
        picks = List.copyOf(picks);
        Objects.requireNonNull(world, "world");
    }

    /**
     * One way somebody picked where the conversation stood still.
     *
     * @param node    the id of the node it stood at
     * @param outcome the way, as {@link Played.Option#outcome()} named it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Pick(@NotNull @ToolField("The node") String node,
                       @NotNull @ToolField("The way picked there") String outcome) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Pick {
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(outcome, "outcome");
        }
    }
}
