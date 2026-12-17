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

package de.splatgames.parison.module.api.extension;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * A typed place in a module where other modules contribute: what the module calls, and the Java type a contribution
 * must have.
 *
 * <p>A module that opens itself to other modules publishes its extension points, and the types they name, in a thin
 * API artifact: interfaces and records only, no implementation. It declares each point in its
 * {@link ParisonModule#define(ModuleSpec) define} with {@link ModuleSpec#extensionPoint(ExtensionPoint)}, and reads
 * what others contributed with {@link Extensions#of(ExtensionPoint)} when it needs it. A map editor that lets other
 * modules add kinds of spawn points keeps the point next to the type in its API package:
 * {@snippet lang=java id=declareExtensionPoint :
 * public static final ModuleId ID = ModuleId.of("acme.maps");
 *
 * public static final ExtensionPoint<SpawnKind> SPAWN_KINDS =
 *         ExtensionPoint.of(ID, "spawn-kinds", 1, SpawnKind.class);
 * }
 *
 * <h2>Id and versioning</h2>
 * The id is {@code <owner>/<name>@<major>}, for example {@code acme.maps/spawn-kinds@1}. The name has 1 to
 * {@value #MAX_NAME_LENGTH} characters: lower-case letters {@code a-z}, digits and single inner hyphens, starting with
 * a letter. The major is part of the id. A change that every existing contribution still satisfies, such as a new
 * {@code default} method on the type, keeps the major; anything else is a new point with the next major. An owner may
 * declare several majors of a point at once, to keep older contributors working for a while. A contribution names
 * the exact point; a contribution to a major the owner does not declare is refused when the server loads the modules,
 * with a reason that names both.
 *
 * <h2>Equality</h2>
 * Two points are equal when owner, name, major and type are equal. The type is compared as a {@link Class}, so a point
 * of the same id whose type comes from another class loader is a different point; the server refuses a contribution
 * to it as one of the wrong type.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param <T> the type every contribution to the point has
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Extensions
 * @see ModuleIntegration
 */
public final class ExtensionPoint<T> {

    /**
     * The maximum number of characters of an extension point name.
     */
    public static final int MAX_NAME_LENGTH = 48;

    /**
     * The module that owns the point.
     */
    @NotNull
    private final ModuleId owner;

    /**
     * The name of the point within the module.
     */
    @NotNull
    private final String name;

    /**
     * The major version of the point.
     */
    private final int major;

    /**
     * The type every contribution has.
     */
    @NotNull
    private final Class<T> type;

    /**
     * The id, {@code <owner>/<name>@<major>}.
     */
    @NotNull
    private final String id;

    /**
     * Creates a point from checked parts.
     *
     * @param owner the owning module
     * @param name  the checked name
     * @param major the checked major
     * @param type  the checked type
     */
    private ExtensionPoint(@NotNull final ModuleId owner,
                           @NotNull final String name,
                           final int major,
                           @NotNull final Class<T> type) {
        this.owner = owner;
        this.name = name;
        this.major = major;
        this.type = type;
        this.id = owner.value() + "/" + name + "@" + major;
    }

    /**
     * Returns the extension point of a module.
     *
     * @param <T>   the type every contribution has
     * @param owner the module that declares the point and calls its contributions
     * @param name  the name of the point within the module, for example {@code spawn-kinds}; see the class comment
     *              for the rules
     * @param major the major version of the point, at least 1
     * @param type  the type every contribution has, usually an interface of the owner's API; neither a primitive type
     *              nor an array type
     * @return the point
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} breaks the rules, {@code major} is less than 1, or {@code type}
     *                                  is a primitive or an array type; the message names the value
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static <T> ExtensionPoint<T> of(@NotNull final ModuleId owner,
                                           @NotNull final String name,
                                           @Range(from = 1, to = Integer.MAX_VALUE) final int major,
                                           @NotNull final Class<T> type) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        if (!isValidName(name)) {
            throw new IllegalArgumentException("Invalid extension point name \"" + name + "\": use 1 to "
                    + MAX_NAME_LENGTH + " lower-case letters a-z, digits and single inner hyphens, starting with a "
                    + "letter, for example spawn-kinds");
        }
        if (major < 1) {
            throw new IllegalArgumentException("The major version of extension point " + owner + "/" + name
                    + " is " + major + "; majors start at 1");
        }
        if (type.isPrimitive() || type.isArray()) {
            throw new IllegalArgumentException("The type of extension point " + owner + "/" + name + "@" + major
                    + " is " + type.getTypeName() + "; use an interface or a class of the module's API");
        }
        return new ExtensionPoint<>(owner, name, major, type);
    }

    /**
     * Tells whether a text is a valid extension point name.
     *
     * @param name the text to check
     * @return {@code true} for names such as {@code spawn-kinds} or {@code columns}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static boolean isValidName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH || name.charAt(0) < 'a' || name.charAt(0) > 'z'
                || name.charAt(name.length() - 1) == '-') {
            return false;
        }
        for (int index = 1; index < name.length(); index++) {
            final char character = name.charAt(index);
            final boolean wordCharacter = (character >= 'a' && character <= 'z')
                    || (character >= '0' && character <= '9');
            if (!wordCharacter && (character != '-' || name.charAt(index - 1) == '-')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tells whether a text is a valid extension point id, {@code <owner>/<name>@<major>}.
     *
     * @param id the text to check
     * @return {@code true} for ids such as {@code acme.maps/spawn-kinds@1}; the major is a decimal number from 1
     *         without leading zeros
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public static boolean isValidId(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        final int slash = id.indexOf('/');
        final int at = id.lastIndexOf('@');
        if (slash < 0 || at < slash) {
            return false;
        }
        final String major = id.substring(at + 1);
        if (major.isEmpty() || major.length() > 9 || major.charAt(0) == '0'
                || !major.chars().allMatch(character -> character >= '0' && character <= '9')) {
            return false;
        }
        return ModuleId.isValid(id.substring(0, slash)) && isValidName(id.substring(slash + 1, at));
    }

    /**
     * Returns the id of the point.
     *
     * @return {@code <owner>/<name>@<major>}, for example {@code acme.maps/spawn-kinds@1}
     */
    @NotNull
    public String id() {
        return this.id;
    }

    /**
     * Returns the module that owns the point.
     *
     * @return the owner
     */
    @NotNull
    public ModuleId owner() {
        return this.owner;
    }

    /**
     * Returns the name of the point within its module.
     *
     * @return the name, for example {@code spawn-kinds}
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns the major version of the point.
     *
     * @return the major, at least 1
     */
    public int major() {
        return this.major;
    }

    /**
     * Returns the type every contribution has.
     *
     * @return the type
     */
    @NotNull
    public Class<T> type() {
        return this.type;
    }

    /**
     * Compares owner, name, major and type.
     *
     * @param other the object to compare with
     * @return {@code true} if {@code other} is an extension point with the same owner, name, major and type
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ExtensionPoint<?> point && this.id.equals(point.id) && this.type == point.type;
    }

    /**
     * Returns a hash code consistent with {@link #equals(Object)}.
     *
     * @return the hash code of the id
     */
    @Override
    public int hashCode() {
        return this.id.hashCode();
    }

    /**
     * Describes the point by its id and type.
     *
     * @return for example {@code ExtensionPoint[acme.maps/spawn-kinds@1 acme.maps.api.SpawnKind]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ExtensionPoint[" + this.id + " " + this.type.getName() + "]";
    }
}
