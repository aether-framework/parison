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

package de.splatgames.parison.world.api.effect;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Names something a module knows about the game that the world does not: how many carrots the player holds, how much
 * somebody likes them.
 *
 * <p>The kind belongs to the module, the subject is what the fact is about. A {@linkplain #count(String, String)
 * counted} fact is a whole number that is never below zero. Because of that something is known about it from the
 * start: after getting one item there is at least one, even if nobody knows how many there were. A module names its
 * facts in one place, because a counted fact and another one of the same kind and subject are two facts.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FactKey {

    /**
     * The longest subject, in characters.
     */
    public static final int MAX_SUBJECT_LENGTH = 256;

    /**
     * What the fact tells, as {@code <module id>:<name>}.
     */
    @NotNull
    private final String kind;

    /**
     * What the fact is about.
     */
    @NotNull
    private final String subject;

    /**
     * Whether the fact is a count.
     */
    private final boolean counted;

    /**
     * Creates a key.
     *
     * @param kind    the kind
     * @param subject the subject
     * @param counted whether the fact is a count
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the kind or the subject is not valid
     */
    private FactKey(@NotNull final String kind, @NotNull final String subject, final boolean counted) {
        final int colon = Objects.requireNonNull(kind, "kind").indexOf(':');
        if (colon < 1 || !ModuleId.isValid(kind.substring(0, colon))
                || !ExtensionPoint.isValidName(kind.substring(colon + 1))) {
            throw new IllegalArgumentException("A fact's kind is <module id>:<name>, unlike \"" + kind + "\"");
        }
        if (Objects.requireNonNull(subject, "subject").isBlank() || subject.length() > MAX_SUBJECT_LENGTH) {
            throw new IllegalArgumentException("A fact's subject has 1 to " + MAX_SUBJECT_LENGTH + " characters");
        }
        this.kind = kind;
        this.subject = subject;
        this.counted = counted;
    }

    /**
     * Names a fact of any value.
     *
     * @param kind    what the fact tells, as {@code <module id>:<name>}, such as {@code acme.shops:mood}
     * @param subject what the fact is about, such as a document's id
     * @return the key
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the kind has another form, or the subject is blank or too long
     */
    @NotNull
    @Contract("_, _ -> new")
    public static FactKey of(@NotNull final String kind, @NotNull final String subject) {
        return new FactKey(kind, subject, false);
    }

    /**
     * Names a fact that counts something: a whole number that is never below zero.
     *
     * @param kind    what is counted, as {@code <module id>:<name>}, such as {@code acme.shops:item}
     * @param subject which one, such as the item's name
     * @return the key
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the kind has another form, or the subject is blank or too long
     */
    @NotNull
    @Contract("_, _ -> new")
    public static FactKey count(@NotNull final String kind, @NotNull final String subject) {
        return new FactKey(kind, subject, true);
    }

    /**
     * Returns what the fact tells.
     *
     * @return the kind, {@code <module id>:<name>}
     */
    @NotNull
    public String kind() {
        return this.kind;
    }

    /**
     * Returns what the fact is about.
     *
     * @return the subject
     */
    @NotNull
    public String subject() {
        return this.subject;
    }

    /**
     * Tells whether the fact is a count.
     *
     * @return {@code true} for a whole number that is never below zero
     */
    public boolean counted() {
        return this.counted;
    }

    /**
     * Refuses a value the fact can never have.
     *
     * @param value the value
     * @return the value
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if the fact is a count and the value is no whole number from zero
     */
    @NotNull
    VariableValue checked(@NotNull final VariableValue value) {
        Objects.requireNonNull(value, "value");
        if (this.counted && !(value instanceof VariableValue.IntegerValue(final long number) && number >= 0)) {
            throw new IllegalArgumentException("The count " + this + " is a whole number from zero, not " + value);
        }
        return value;
    }

    /**
     * Compares by kind, subject and whether the fact is a count.
     *
     * @param other the other object
     * @return {@code true} if both name the same fact
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final FactKey that && this.kind.equals(that.kind)
                && this.subject.equals(that.subject) && this.counted == that.counted;
    }

    /**
     * Returns the hash code of the names.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.kind, this.subject, this.counted);
    }

    /**
     * Returns the fact's name for messages.
     *
     * @return the kind and the subject, such as {@code acme.shops:item carrot}
     */
    @NotNull
    @Override
    public String toString() {
        return this.kind + " " + this.subject;
    }
}
