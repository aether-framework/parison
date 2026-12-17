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

package de.splatgames.parison.module.api.tool;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.jetbrains.annotations.NotNull;

/**
 * Describes one field of a tool's input or output, or of a prompt's arguments, for the agent that calls it.
 *
 * <p>An agent knows a tool only from the tool's description and the descriptions of its fields; they are its whole
 * documentation. Every component of a tool's input record, of a prompt's argument record and of every record they
 * contain therefore carries a description, and a declaration with an undescribed component is refused with a message
 * that names it. Output components should be described as well, so the agent reads the result correctly.
 * {@snippet lang=java id=describeToolFields :
 * public record FindTerms(
 *         @ToolField(value = "Text the term or its translation contains; empty for every term",
 *                 example = "sword") String text,
 *         @ToolField(value = "The most terms to return", min = 1, max = 200) int limit) {
 * }
 * }
 *
 * <h2>Writing a description</h2>
 * Say what the value is and where the agent gets it from, in one or two sentences: "Id of the translation table, as
 * strings_read returned it". Name units and forms ("Language code, for example ja"). A description states facts about
 * the field; it never gives the model instructions, since a client shows it to the model as trusted text.
 *
 * <h2>Bounds</h2>
 * The bounds become part of the JSON Schema the agent sees, and Parison checks the input against them before the tool
 * runs, so a tool receives no value outside them. A bound left at its default does not apply. {@link #min()} and
 * {@link #max()} bound numbers, {@link #maxLength()} the characters of a text, {@link #maxItems()} the elements of a
 * list or the entries of a map.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolRef
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface ToolField {

    /**
     * The value of a bound that does not apply.
     */
    long UNBOUNDED = -1;

    /**
     * Returns the description of the field.
     *
     * @return one or two sentences: what the value is and where the agent gets it from; not blank
     */
    @NotNull
    String value();

    /**
     * Returns an example value, as JSON text would show it without quotes.
     *
     * @return the example, for example {@code ja}; empty for none
     */
    @NotNull
    String example() default "";

    /**
     * Returns the smallest value of a number.
     *
     * @return the lower bound, inclusive; {@link Long#MIN_VALUE} for none
     */
    long min() default Long.MIN_VALUE;

    /**
     * Returns the largest value of a number.
     *
     * @return the upper bound, inclusive; {@link Long#MAX_VALUE} for none
     */
    long max() default Long.MAX_VALUE;

    /**
     * Returns the most characters of a text.
     *
     * @return the bound; {@link #UNBOUNDED} for none
     */
    long maxLength() default UNBOUNDED;

    /**
     * Returns the most elements of a list or entries of a map.
     *
     * @return the bound; {@link #UNBOUNDED} for none
     */
    long maxItems() default UNBOUNDED;
}
