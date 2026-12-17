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

package de.splatgames.parison.module.api.service;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * The name and the Java interface of a service a module publishes for other modules to read its data through.
 *
 * <p>A host module keeps the reference next to the interface in its API package, publishes the service in its
 * {@link ParisonModule#define(ModuleSpec) define} with {@link ModuleSpec#service(ServiceRef, String, ServiceProvider)},
 * and other modules ask for it with {@link Services#find(ServiceRef, String)}. A map editor that lets other modules
 * look up the spawn points of its maps declares:
 * {@snippet lang=java id=declareServiceRef :
 * public static final ServiceRef<Spawns> SPAWNS = ServiceRef.of(ID, "spawns", 1, Spawns.class);
 * }
 *
 * <h2>Id and versions</h2>
 * The id is {@code <owner>/<name>@<major>}, for example {@code acme.maps/spawns@1}, with the name rules of an
 * {@link ExtensionPoint}. The major is part of the id: a change that every existing caller still compiles and runs
 * against, such as a new {@code default} method, keeps it and raises the minor of the version the host publishes;
 * anything else is a new reference with the next major. A host may publish several majors at once.
 *
 * <h2>Equality</h2>
 * Two references are equal when owner, name, major and interface are equal. The interface is compared as a
 * {@link Class}, so a reference whose interface comes from another class loader, as in a module that bundled the
 * host's API instead of depending on it with {@code provided} scope, finds nothing.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param <S> the interface of the service
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Services
 * @see ServiceProvider
 */
public final class ServiceRef<S> {

    /**
     * The module that publishes the service.
     */
    @NotNull
    private final ModuleId owner;

    /**
     * The name of the service within the module.
     */
    @NotNull
    private final String name;

    /**
     * The major version of the service.
     */
    private final int major;

    /**
     * The interface of the service.
     */
    @NotNull
    private final Class<S> type;

    /**
     * The id, {@code <owner>/<name>@<major>}.
     */
    @NotNull
    private final String id;

    /**
     * Creates a reference from checked parts.
     *
     * @param owner the publishing module
     * @param name  the checked name
     * @param major the checked major
     * @param type  the checked interface
     */
    private ServiceRef(@NotNull final ModuleId owner,
                       @NotNull final String name,
                       final int major,
                       @NotNull final Class<S> type) {
        this.owner = owner;
        this.name = name;
        this.major = major;
        this.type = type;
        this.id = owner.value() + "/" + name + "@" + major;
    }

    /**
     * Returns the reference of a module's service.
     *
     * @param <S>   the interface of the service
     * @param owner the module that publishes the service
     * @param name  the name of the service within the module, for example {@code spawns}; the rules of
     *              {@link ExtensionPoint#isValidName(String)}
     * @param major the major version, at least 1
     * @param type  the interface of the service, part of the owner's API; Parison hands callers a guard that
     *              implements it, so it must be an interface
     * @return the reference
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} breaks the rules, {@code major} is less than 1, or {@code type}
     *                                  is not an interface; the message names the value
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static <S> ServiceRef<S> of(@NotNull final ModuleId owner,
                                       @NotNull final String name,
                                       @Range(from = 1, to = Integer.MAX_VALUE) final int major,
                                       @NotNull final Class<S> type) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        if (!ExtensionPoint.isValidName(name)) {
            throw new IllegalArgumentException("Invalid service name \"" + name + "\": use 1 to "
                    + ExtensionPoint.MAX_NAME_LENGTH + " lower-case letters a-z, digits and single inner hyphens, "
                    + "starting with a letter, for example spawns");
        }
        if (major < 1) {
            throw new IllegalArgumentException("The major version of service " + owner + "/" + name + " is " + major
                    + "; majors start at 1");
        }
        if (!type.isInterface() || type.isAnnotation()) {
            throw new IllegalArgumentException("The type of service " + owner + "/" + name + "@" + major + " is "
                    + type.getTypeName() + "; a service is an interface of the module's API");
        }
        return new ServiceRef<>(owner, name, major, type);
    }

    /**
     * Returns the id of the service.
     *
     * @return {@code <owner>/<name>@<major>}, for example {@code acme.maps/spawns@1}
     */
    @NotNull
    public String id() {
        return this.id;
    }

    /**
     * Returns the module that publishes the service.
     *
     * @return the owner
     */
    @NotNull
    public ModuleId owner() {
        return this.owner;
    }

    /**
     * Returns the name of the service within its module.
     *
     * @return the name, for example {@code spawns}
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns the major version of the service.
     *
     * @return the major, at least 1
     */
    public int major() {
        return this.major;
    }

    /**
     * Returns the interface of the service.
     *
     * @return the interface
     */
    @NotNull
    public Class<S> type() {
        return this.type;
    }

    /**
     * Compares owner, name, major and interface.
     *
     * @param other the object to compare with
     * @return {@code true} if {@code other} is a reference with the same id and the same interface
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ServiceRef<?> ref && this.id.equals(ref.id) && this.type == ref.type;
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
     * Describes the reference by its id and interface.
     *
     * @return for example {@code ServiceRef[acme.maps/spawns@1 acme.maps.api.Spawns]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ServiceRef[" + this.id + " " + this.type.getName() + "]";
    }
}
