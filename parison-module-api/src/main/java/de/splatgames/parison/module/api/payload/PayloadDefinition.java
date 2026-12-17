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

package de.splatgames.parison.module.api.payload;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A payload type as its contributing module declares it: the type, the current data version, and the Aether
 * Datafixers bootstrap whose fixes bring older payloads to it.
 *
 * <p>{@link ModuleDefinition#payloads()} lists the payload types a module declares with
 * {@link ModuleSpec#payload(PayloadType, DataVersion, DataFixerBootstrap)}. Parison builds a data fixer from the
 * bootstrap and migrates every stored payload of the type with it, from the payload's
 * {@link ContributedPayload#version()} to {@link #current()}, whenever it reads or imports the document that holds the
 * payload.
 *
 * <p>The bootstrap follows the rules of a document type's bootstrap: a schema for the current version and none above
 * it, and every fix registered under {@link PayloadType#typeReference()}, leading no higher than the current version.
 * Its {@code registerSchemas} and {@code registerFixes} run when the module is checked and again when Parison builds
 * the fixer, so they must not depend on running only once.
 *
 * <p>Instances are immutable and thread-safe as far as the bootstrap is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContributedPayload
 */
public final class PayloadDefinition {

    /**
     * The payload type.
     */
    @NotNull
    private final PayloadType type;

    /**
     * The current data version.
     */
    @NotNull
    private final DataVersion current;

    /**
     * The bootstrap with the fixes.
     */
    @NotNull
    private final DataFixerBootstrap bootstrap;

    /**
     * The codec of the current version, or {@code null} if the type is declared without one.
     */
    @Nullable
    private final Codec<?> codec;

    /**
     * Creates a definition.
     *
     * @param type      the payload type
     * @param current   the current data version
     * @param bootstrap the bootstrap
     * @param codec     the codec of the current version, or {@code null} if there is none
     */
    private PayloadDefinition(@NotNull final PayloadType type,
                              @NotNull final DataVersion current,
                              @NotNull final DataFixerBootstrap bootstrap,
                              @Nullable final Codec<?> codec) {
        this.type = type;
        this.current = current;
        this.bootstrap = bootstrap;
        this.codec = codec;
    }

    /**
     * Returns the definition of a payload type. A module declares its payload types in {@code define} instead, where
     * they are checked; this factory is for that check and for tools that hold a definition of their own.
     *
     * @param type      the payload type
     * @param current   the current data version, at least 1
     * @param bootstrap the bootstrap with the schemas and fixes; not run here
     * @return the definition
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code current} is less than 1
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static PayloadDefinition of(@NotNull final PayloadType type,
                                       @NotNull final DataVersion current,
                                       @NotNull final DataFixerBootstrap bootstrap) {
        return checked(type, current, bootstrap, null);
    }

    /**
     * Returns the definition of a payload type with the codec of its current version, as a
     * {@link PayloadContribution} that brings its own declaration returns it.
     *
     * @param type      the payload type
     * @param current   the current data version, at least 1
     * @param bootstrap the bootstrap with the schemas and fixes; not run here
     * @param codec     the codec of the current version
     * @return the definition
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code current} is less than 1
     * @see PayloadContribution#declaration()
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static PayloadDefinition of(@NotNull final PayloadType type,
                                       @NotNull final DataVersion current,
                                       @NotNull final DataFixerBootstrap bootstrap,
                                       @NotNull final Codec<?> codec) {
        return checked(type, current, bootstrap, Objects.requireNonNull(codec, "codec"));
    }

    /**
     * Checks the parts and creates the definition.
     *
     * @param type      the payload type
     * @param current   the current data version
     * @param bootstrap the bootstrap
     * @param codec     the codec, or {@code null} if there is none
     * @return the definition
     */
    @NotNull
    private static PayloadDefinition checked(@NotNull final PayloadType type,
                                             @NotNull final DataVersion current,
                                             @NotNull final DataFixerBootstrap bootstrap,
                                             @Nullable final Codec<?> codec) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(bootstrap, "bootstrap");
        if (current.getVersion() < 1) {
            throw new IllegalArgumentException("The payload type " + type + " declares data version "
                    + current.getVersion() + "; data versions start at 1");
        }
        return new PayloadDefinition(type, current, bootstrap, codec);
    }

    /**
     * Returns the payload type.
     *
     * @return the type
     */
    @NotNull
    public PayloadType type() {
        return this.type;
    }

    /**
     * Returns the current data version.
     *
     * @return the version payloads are migrated to
     */
    @NotNull
    public DataVersion current() {
        return this.current;
    }

    /**
     * Returns the bootstrap.
     *
     * @return the bootstrap with the schemas and fixes
     */
    @NotNull
    public DataFixerBootstrap bootstrap() {
        return this.bootstrap;
    }

    /**
     * Returns the codec of the current version.
     *
     * @return the codec, or empty if the type is declared without one
     * @since 0.1.0
     */
    @NotNull
    public Optional<Codec<?>> codec() {
        return Optional.ofNullable(this.codec);
    }

    /**
     * Describes the definition by its type and version.
     *
     * @return for example {@code PayloadDefinition[acme.npc:spot 2]}
     */
    @NotNull
    @Override
    public String toString() {
        return "PayloadDefinition[" + this.type + " " + this.current.getVersion() + "]";
    }
}
