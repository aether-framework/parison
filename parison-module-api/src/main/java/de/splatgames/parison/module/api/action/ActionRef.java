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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * The name and the typed input and output of an action: server code of a module that the module's own browser code
 * calls.
 *
 * <p>A module keeps the reference as a constant in its API package, so its browser code, its tests and the modules
 * that build on it can name the action, and declares the action with
 * {@link ModuleSpec#action(ActionRef, ActionProvider)}. The constant names the module, the action's name, the version
 * and the two records, for example a {@code key_rename} action of version 1 that takes a {@code RenameKey} record and
 * answers with a {@code RenamedKey} record.
 *
 * <h2>Name</h2>
 * The name has 1 to {@value #MAX_NAME_LENGTH} characters: lower-case letters {@code a-z}, digits and underscores,
 * starting with a letter; the browser calls the action as {@code <module>.<name>}, {@link #id()}, at most
 * {@value #MAX_ID_LENGTH} characters. Name it like a tool, after the concept and what is done with it:
 * {@code key_rename}, {@code sheet_compose}.
 *
 * <h2>Input and output</h2>
 * Input and output are public records the module's codecs can derive, see
 * {@link de.splatgames.parison.module.api.data.RecordCodecs}; the browser sends the input as JSON and receives the
 * output as JSON. Unlike a tool's records they need no field descriptions, since no agent reads them.
 *
 * <h2>Versions</h2>
 * The version is the version of the input and output records. Raise it with every change the browser code of an older
 * release of the module must not send: a removed or renamed field, a new required field, a changed meaning. A module
 * offers one version of a name at a time; a call that names another version is refused.
 *
 * <h2>Equality</h2>
 * Two references are equal when module, name, version, input and output are equal.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param <I> the input record
 * @param <O> the output record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActionProvider
 * @see ActionSpec
 */
public final class ActionRef<I extends Record, O extends Record> {

    /**
     * The most characters of an action's name.
     */
    public static final int MAX_NAME_LENGTH = 48;

    /**
     * The most characters of an action's id, {@code <module>.<name>}.
     */
    public static final int MAX_ID_LENGTH = 64;

    /**
     * The form of an action's name.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0," + (MAX_NAME_LENGTH - 1) + "}");

    /**
     * The module that offers the action.
     */
    @NotNull
    private final ModuleId module;

    /**
     * The action's name within the module.
     */
    @NotNull
    private final String name;

    /**
     * The version of the input and output.
     */
    private final int version;

    /**
     * The input record.
     */
    @NotNull
    private final Class<I> input;

    /**
     * The output record.
     */
    @NotNull
    private final Class<O> output;

    /**
     * Creates a reference from checked parts.
     *
     * @param module  the offering module
     * @param name    the checked name
     * @param version the checked version
     * @param input   the input record
     * @param output  the output record
     */
    private ActionRef(@NotNull final ModuleId module,
                      @NotNull final String name,
                      final int version,
                      @NotNull final Class<I> input,
                      @NotNull final Class<O> output) {
        this.module = module;
        this.name = name;
        this.version = version;
        this.input = input;
        this.output = output;
    }

    /**
     * Returns the reference of a module's action.
     *
     * @param <I>     the input record
     * @param <O>     the output record
     * @param module  the module that offers the action
     * @param name    the action's name within the module, for example {@code key_rename}; see the class comment
     * @param version the version of the input and output, at least 1
     * @param input   the input record
     * @param output  the output record
     * @return the reference
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} breaks the rules, {@code <module>.<name>} is longer than
     *                                  {@value #MAX_ID_LENGTH} characters, or {@code version} is less than 1; the
     *                                  message names the value
     */
    @NotNull
    @Contract("_, _, _, _, _ -> new")
    public static <I extends Record, O extends Record> ActionRef<I, O> of(@NotNull final ModuleId module,
                                                                          @NotNull final String name,
                                                                          @Range(from = 1, to = Integer.MAX_VALUE)
                                                                          final int version,
                                                                          @NotNull final Class<I> input,
                                                                          @NotNull final Class<O> output) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid action name \"" + name + "\": use 1 to " + MAX_NAME_LENGTH
                    + " lower-case letters a-z, digits and underscores, starting with a letter, for example "
                    + "key_rename");
        }
        if (module.value().length() + 1 + name.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException("The action id " + module.value() + "." + name + " has more than "
                    + MAX_ID_LENGTH + " characters; choose a shorter name");
        }
        if (version < 1) {
            throw new IllegalArgumentException("The version of action " + module.value() + "." + name + " is "
                    + version + "; versions start at 1");
        }
        return new ActionRef<>(module, name, version, input, output);
    }

    /**
     * Returns the module that offers the action.
     *
     * @return the module's id
     */
    @NotNull
    public ModuleId module() {
        return this.module;
    }

    /**
     * Returns the action's name within the module.
     *
     * @return the name, for example {@code key_rename}
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns the version of the input and output.
     *
     * @return the version, at least 1
     */
    public int version() {
        return this.version;
    }

    /**
     * Returns the input record.
     *
     * @return the record class
     */
    @NotNull
    public Class<I> input() {
        return this.input;
    }

    /**
     * Returns the output record.
     *
     * @return the record class
     */
    @NotNull
    public Class<O> output() {
        return this.output;
    }

    /**
     * Returns the id the browser calls the action by.
     *
     * @return {@code <module>.<name>}, for example {@code core.npc.key_rename}
     */
    @NotNull
    public String id() {
        return this.module.value() + "." + this.name;
    }

    /**
     * Compares module, name, version, input and output.
     *
     * @param other the object to compare with
     * @return {@code true} if {@code other} is an equal reference
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ActionRef<?, ?> ref && this.module.equals(ref.module)
                && this.name.equals(ref.name) && this.version == ref.version && this.input.equals(ref.input)
                && this.output.equals(ref.output);
    }

    /**
     * Returns a hash code over module, name and version.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.module, this.name, this.version);
    }

    /**
     * Returns the id and the version.
     *
     * @return for example {@code core.npc.key_rename v1}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id() + " v" + this.version;
    }
}
