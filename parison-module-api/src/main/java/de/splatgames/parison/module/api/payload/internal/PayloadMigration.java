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

package de.splatgames.parison.module.api.payload.internal;

import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The server's hook into {@link ContributedPayload#CODEC}: a migration that applies to every payload the codec decodes
 * on the current thread while the server runs a piece of work.
 *
 * <p>The server decodes a document with its module's codec to check and canonicalize it; with this hook in place, each
 * payload the host's codec decodes through {@link ContributedPayload#CODEC} is passed to the migration, and the host
 * encodes the migrated payload back. Payloads are therefore found exactly where the host's codec declares them, never
 * by their shape somewhere else in the document, and a value the codec cannot decode as a payload is never touched.
 *
 * <p>Not for modules: a module that calls this class fails its build. Instances do not exist; the class is
 * thread-safe, each thread having its own migration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PayloadMigration {

    /**
     * The migration of the current thread, or {@code null} outside {@link #during(UnaryOperator, Supplier)}.
     */
    private static final ThreadLocal<UnaryOperator<ContributedPayload>> CURRENT = new ThreadLocal<>();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private PayloadMigration() {
    }

    /**
     * Runs work with a migration applied to every payload {@link ContributedPayload#CODEC} decodes on this thread.
     *
     * @param <R>       the result type
     * @param migration migrates one payload; it must contain its own failures and return the payload itself when
     *                  nothing changes
     * @param work      the work, such as decoding and encoding a document with its module's codec
     * @return what the work returns
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static <R> R during(@NotNull final UnaryOperator<ContributedPayload> migration,
                               @NotNull final Supplier<R> work) {
        Objects.requireNonNull(migration, "migration");
        Objects.requireNonNull(work, "work");
        final UnaryOperator<ContributedPayload> before = CURRENT.get();
        CURRENT.set(migration);
        try {
            return work.get();
        } finally {
            if (before == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(before);
            }
        }
    }

    /**
     * Applies the migration of the current thread to a decoded payload.
     *
     * @param payload the payload the codec decoded
     * @return the migrated payload, or {@code payload} itself outside {@link #during(UnaryOperator, Supplier)} or when
     *         the migration returns {@code null}
     * @throws NullPointerException if {@code payload} is {@code null}
     */
    @NotNull
    public static ContributedPayload apply(@NotNull final ContributedPayload payload) {
        Objects.requireNonNull(payload, "payload");
        final UnaryOperator<ContributedPayload> migration = CURRENT.get();
        if (migration == null) {
            return payload;
        }
        final ContributedPayload migrated = migration.apply(payload);
        return migrated == null ? payload : migrated;
    }
}
