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

package de.splatgames.parison.server.content.document.service.parts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Tests the budget of object searches per person, on a clock the test moves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SearchBudgetTest {

    @Test
    @DisplayName("a person may search 10 times at once, then 5 times a second, and is told when to come back")
    void burstThenRate() {
        final SettableClock clock = new SettableClock();
        final SearchBudget budget = new SearchBudget(clock);
        final UUID person = UUID.randomUUID();

        for (int index = 0; index < 10; index++) {
            budget.take(person);
        }
        assertThatThrownBy(() -> budget.take(person)).isInstanceOfSatisfying(ApiException.class, refused -> {
            assertThat(refused.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(refused.retryAfter()).isEqualTo(Duration.ofMillis(200));
        });
        budget.take(UUID.randomUUID());
        clock.advance(Duration.ofMillis(250));
        budget.take(person);
        assertThatThrownBy(() -> budget.take(person)).isInstanceOf(ApiException.class);
        clock.advance(Duration.ofSeconds(10));
        for (int index = 0; index < 10; index++) {
            budget.take(person);
        }
        assertThatThrownBy(() -> budget.take(person)).isInstanceOf(ApiException.class);
    }

    @Test
    @DisplayName("a rate or burst that is not positive is refused")
    void bounds() {
        assertThatThrownBy(() -> new SearchBudget(new SettableClock(), 0, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SearchBudget(new SettableClock(), 1, 0.5))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
