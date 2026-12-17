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

package de.splatgames.parison.module.api.document.write;

import de.splatgames.parison.module.api.ModuleId;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where a change of a document comes from, as an {@link EditGuard} is told.
 *
 * <p>A change a module's action or tool produced names that module, whether a person ran the action from an editor
 * or an agent called the tool. Every other change names none: a person's save in an editor, an import into an
 * existing document, the acceptance of a suggestion that recorded no module, and the restore of an earlier state from
 * the history. A guard that lets only its own module make some change therefore asks
 * {@code source.is(MY_MODULE)}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EditSource {

    /**
     * The source of every change no module produced.
     */
    @NotNull
    private static final EditSource NONE = new EditSource(null);

    /**
     * The module that produced the change, or {@code null} if none did.
     */
    @Nullable
    private final ModuleId module;

    /**
     * Creates a source.
     *
     * @param module the module that produced the change, or {@code null} if none did
     */
    private EditSource(@Nullable final ModuleId module) {
        this.module = module;
    }

    /**
     * Returns the source of a change no module produced, such as a person's save in an editor.
     *
     * @return the source naming no module
     */
    @NotNull
    @Contract(pure = true)
    public static EditSource direct() {
        return NONE;
    }

    /**
     * Returns the source of a change a module's action or tool produced.
     *
     * @param module the module
     * @return the source naming {@code module}
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static EditSource of(@NotNull final ModuleId module) {
        return new EditSource(Objects.requireNonNull(module, "module"));
    }

    /**
     * Returns the module whose action or tool produced the change.
     *
     * @return the module, or empty for a change no module produced
     */
    @NotNull
    @Contract(pure = true)
    public Optional<ModuleId> module() {
        return Optional.ofNullable(this.module);
    }

    /**
     * Tells whether a module's action or tool produced the change.
     *
     * @param module the module
     * @return {@code true} if the change comes from {@code module}
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @Contract(pure = true)
    public boolean is(@NotNull final ModuleId module) {
        return Objects.requireNonNull(module, "module").equals(this.module);
    }

    /**
     * Compares the module of two sources.
     *
     * @param other the other object
     * @return {@code true} if {@code other} is a source naming the same module, or none like this one
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return other instanceof final EditSource source && Objects.equals(this.module, source.module);
    }

    /**
     * Returns a hash of the module.
     *
     * @return the hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hashCode(this.module);
    }

    /**
     * Describes the source for messages.
     *
     * @return {@code direct} or the module's id
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.module == null ? "direct" : this.module.value();
    }
}
