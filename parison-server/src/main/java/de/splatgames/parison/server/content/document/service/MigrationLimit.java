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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.server.common.web.ApiException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Limits how many content migrations one user runs at the same time.
 *
 * <p>A migration request runs a module's data fixes on a body of up to the request body limit and builds its tree in
 * memory several times over, and reading the project is enough to send one. One user may therefore run at most
 * {@value #MAX_PER_USER} at once; a further one is refused with {@code 429} until one of them ends. A client that
 * migrates the unsaved changes of its open editors one after the other never reaches the limit.
 *
 * <p>The limit is thread-safe; a user without running migrations takes no memory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentService#migrate
 */
@Component
public class MigrationLimit {

    /**
     * The most migrations one user may run at the same time.
     */
    public static final int MAX_PER_USER = 4;

    /**
     * The running migrations per user; a user leaves the map when the last one ends.
     */
    @NotNull
    private final Map<UUID, Integer> running = new ConcurrentHashMap<>();

    /**
     * Creates the limit; Spring instantiates it while scanning components.
     */
    public MigrationLimit() {
        // Spring creates the instance; the map starts empty.
    }

    /**
     * Runs a migration for a user if the user runs fewer than {@value #MAX_PER_USER} at the moment.
     *
     * @param <T>       the result type
     * @param user      the user's id
     * @param migration the migration, which returns a result
     * @return the migration's result
     * @throws NullPointerException if an argument or the migration's result is {@code null}
     * @throws ApiException with status 429 if the user already runs {@value #MAX_PER_USER} migrations, or whatever the
     *                      migration throws
     */
    @NotNull
    public <T> T run(@NotNull final UUID user, @NotNull final Supplier<T> migration) {
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(migration, "migration");
        final boolean[] admitted = new boolean[1];
        this.running.compute(user, (id, count) -> {
            final int current = count == null ? 0 : count;
            admitted[0] = current < MAX_PER_USER;
            return admitted[0] ? current + 1 : current;
        });
        if (!admitted[0]) {
            throw ApiException.tooManyRequests("You already run " + MAX_PER_USER + " migrations at the same time; "
                    + "wait for one of them to finish");
        }
        try {
            return Objects.requireNonNull(migration.get(), "result");
        } finally {
            this.running.computeIfPresent(user, (id, count) -> count <= 1 ? null : count - 1);
        }
    }

    /**
     * Returns how many migrations a user runs at the moment.
     *
     * @param user the user's id
     * @return the number of running migrations
     */
    int running(@NotNull final UUID user) {
        return this.running.getOrDefault(user, 0);
    }
}
