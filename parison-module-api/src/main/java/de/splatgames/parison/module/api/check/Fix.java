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


package de.splatgames.parison.module.api.check;

import de.splatgames.parison.module.api.action.ActionRef;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A repair a person can apply to a problem with one click: an action of the module with its input.
 *
 * <p>Applying a fix runs the action as the person who clicked it, under their rights, exactly as if the module's
 * browser code had called it; a fix never bypasses a check. The action must be one the module declares; the problem
 * is checked again once the action's edits are stored.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param title  what the fix does, for the person, for example {@code Point to Mira}; not blank, at most
 *               {@value #MAX_TITLE_LENGTH} characters, no line breaks
 * @param action the action that repairs the problem
 * @param input  the action's input, an instance of the action's input record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Problem#withFix(Fix)
 */
public record Fix(@NotNull String title, @NotNull ActionRef<?, ?> action, @NotNull Record input) {

    /**
     * The most characters of a fix's title.
     */
    public static final int MAX_TITLE_LENGTH = 64;

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the title is blank, too long or has a line break, or the input is not an
     *                                  instance of the action's input record
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Fix {
        Problem.checkText(Objects.requireNonNull(title, "title"), "fix title", MAX_TITLE_LENGTH);
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(input, "input");
        if (!action.input().isInstance(input)) {
            throw new IllegalArgumentException("The fix \"" + title + "\" gives the action " + action + " a "
                    + input.getClass().getSimpleName() + "; it takes a " + action.input().getSimpleName());
        }
    }

    /**
     * Returns a fix with a typed input.
     *
     * @param <I>    the action's input record
     * @param title  what the fix does, for the person
     * @param action the action that repairs the problem
     * @param input  the action's input
     * @return the fix
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the title breaks the rules
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <I extends Record> Fix of(@NotNull final String title,
                                            @NotNull final ActionRef<I, ?> action,
                                            @NotNull final I input) {
        return new Fix(title, action, input);
    }
}
