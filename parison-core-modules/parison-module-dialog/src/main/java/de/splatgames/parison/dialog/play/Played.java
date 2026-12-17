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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How far a conversation got, and what is true there.
 *
 * <p>Texts are named and never sent, because the browser may hold newer ones. Every {@code why} and {@code state} is a
 * word that may get company later; a reader that meets one it does not know offers nothing to pick there.
 *
 * <p>What is true is told by names: {@code minute}, {@code weekday} and {@code period}, {@code flag:} with 1 or 0,
 * {@code variable:} and {@code input:} with the id behind it, and {@code fact:} with the fact. What nobody knows, or
 * what the person may not see, is missing.
 *
 * @param of      a short text that is the same as long as the conversation, its start and what is assumed are
 * @param used    how many of the picks fitted; the rest was picked in a conversation that has changed since
 * @param steps   every node that was passed, in order; one can come several times
 * @param stop    why it stands still, and what can be picked
 * @param notes   what was assumed, passed over or could not be worked out
 * @param taken   the answers that can be given only once and were given
 * @param sure    whether the world is as {@code now} says; {@code false} once something may have changed anything
 * @param now     what is true where it stands still
 * @param before  what was true at the start, of everything in {@code changed}
 * @param changed the names of what is different now, sorted
 * @param start   what to assume to go on from here in the next play, in the form a play is asked with
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Played(@NotNull @ToolField("What it was worked out from") String of,
                     @ToolField("How many picks fitted") int used,
                     @NotNull @Unmodifiable @ToolField("The nodes passed, in order") List<Step> steps,
                     @NotNull @ToolField("Why it stands still") Stop stop,
                     @NotNull @Unmodifiable @ToolField("What was assumed or passed over") List<Note> notes,
                     @NotNull @Unmodifiable @ToolField("Answers given that exist only once") List<Step> taken,
                     @ToolField("Whether nothing may have changed unseen") boolean sure,
                     @NotNull @Unmodifiable @ToolField("What is true now") Map<String, VariableValue> now,
                     @NotNull @Unmodifiable @ToolField("What was true at the start") Map<String, VariableValue> before,
                     @NotNull @Unmodifiable @ToolField("The names of what is different") List<String> changed,
                     @NotNull @ToolField("What to assume to go on from here") Sent start) {

    /**
     * Copies the lists and the maps.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Played {
        Objects.requireNonNull(of, "of");
        steps = List.copyOf(steps);
        Objects.requireNonNull(stop, "stop");
        notes = List.copyOf(notes);
        taken = List.copyOf(taken);
        now = Collections.unmodifiableMap(new LinkedHashMap<>(now));
        before = Collections.unmodifiableMap(new LinkedHashMap<>(before));
        changed = List.copyOf(changed);
        Objects.requireNonNull(start, "start");
    }

    /**
     * A node that was passed.
     *
     * @param node    the id of the node
     * @param outcome the way it went, where it has several
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Step(@NotNull @ToolField("The node") String node,
                       @NotNull @ToolField("The way it went") Optional<String> outcome) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Step {
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(outcome, "outcome");
        }
    }

    /**
     * Where the conversation stands still.
     *
     * @param why     {@code choice}, {@code ask}, {@code call}, {@code end}, {@code over}, {@code nowhere},
     *                {@code loop} or {@code too-long}
     * @param node    the id of the node it stands at, or empty behind the last one
     * @param options what can be picked, and what cannot with the reason; none where it is over
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stop(@NotNull @ToolField("The reason") String why,
                       @NotNull @ToolField("The node it stands at") Optional<String> node,
                       @NotNull @Unmodifiable @ToolField("The ways from here") List<Option> options) {

        /**
         * Copies the options.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Stop {
            Objects.requireNonNull(why, "why");
            Objects.requireNonNull(node, "node");
            options = List.copyOf(options);
        }
    }

    /**
     * A way from where the conversation stands still.
     *
     * @param outcome     the way, to be sent back as {@link PlayRequest.Pick#outcome()}
     * @param state       {@code offered}, {@code maybe} when nobody can tell, {@code not-now} or {@code taken}; only
     *                    the first two can be picked
     * @param text        the name of its text in the conversation, if it has one
     * @param explanation why it is or is not offered, if it has a condition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Option(@NotNull @ToolField("The way") String outcome,
                         @NotNull @ToolField("Whether it can be picked") String state,
                         @NotNull @ToolField("The name of its text") Optional<String> text,
                         @NotNull @ToolField("Why") Optional<Explanation> explanation) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Option {
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(explanation, "explanation");
        }
    }

    /**
     * Something a person should know about how the conversation got here.
     *
     * @param step   the place in the list of steps it happened at first
     * @param node   the id of the node
     * @param why    {@code picked-maybe}, {@code no-answer}, {@code module-off}, {@code unknown-node},
     *               {@code unreadable}, {@code unknown-change}, {@code call}, {@code not-counted} or {@code unsure}
     * @param reason the reason in the words of the module that added the node, if it gives one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Note(@ToolField("The place in the steps") int step,
                       @NotNull @ToolField("The node") String node,
                       @NotNull @ToolField("What happened") String why,
                       @NotNull @ToolField("Why, in words") Optional<LocalizedText> reason) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Note {
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(why, "why");
            Objects.requireNonNull(reason, "reason");
        }
    }
}
