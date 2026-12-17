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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.web.ApiException;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Tests that {@link MigrationLimit} admits four migrations per user at a time and frees each slot when its migration
 * ends, however it ends.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MigrationLimitTest {

    /**
     * A user.
     */
    private static final UUID ADA = UUID.fromString("01a20a21-2cc6-77fb-97e9-d8e41e2a63cc");

    /**
     * Another user.
     */
    private static final UUID BOB = UUID.fromString("01a20a21-2cc6-77fb-97e9-d8e41e2a63cd");

    @Test
    @DisplayName("admits four running migrations per user, refuses a fifth with 429, and admits other users")
    void limitsPerUser() {
        final MigrationLimit limit = new MigrationLimit();

        final String result = nest(limit, MigrationLimit.MAX_PER_USER, () -> {
            assertThat(limit.running(ADA)).isEqualTo(MigrationLimit.MAX_PER_USER);
            assertThatThrownBy(() -> limit.run(ADA, () -> "fifth")).isInstanceOf(ApiException.class)
                    .extracting(exception -> ((ApiException) exception).status())
                    .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            return limit.run(BOB, () -> "other user");
        });

        assertThat(result).isEqualTo("other user");
        assertThat(limit.running(ADA)).isZero();
        assertThat(limit.run(ADA, () -> "again")).isEqualTo("again");
    }

    @Test
    @DisplayName("a migration that fails frees its slot")
    void freesFailedMigrations() {
        final MigrationLimit limit = new MigrationLimit();

        for (int index = 0; index <= MigrationLimit.MAX_PER_USER; index++) {
            assertThatThrownBy(() -> limit.run(ADA, () -> {
                throw ApiException.invalid("broken");
            })).hasMessage("broken");
        }

        assertThat(limit.running(ADA)).isZero();
    }

    /**
     * Runs work inside nested migrations of the user {@link #ADA}.
     *
     * @param limit the limit
     * @param depth how many migrations to nest
     * @param work  the work in the innermost one
     * @return the work's result
     */
    @NotNull
    private static String nest(@NotNull final MigrationLimit limit,
                               final int depth,
                               @NotNull final Supplier<String> work) {
        if (depth == 0) {
            return work.get();
        }
        return limit.run(ADA, () -> nest(limit, depth - 1, work));
    }
}
