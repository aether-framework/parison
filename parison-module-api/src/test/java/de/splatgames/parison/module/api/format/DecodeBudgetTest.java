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

package de.splatgames.parison.module.api.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.extension.Extensions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@link DecodeBudget} and of how contexts share it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DecodeBudgetTest {

    @Test
    @DisplayName("a claim takes bytes while they last, and a claim beyond them takes nothing")
    void claims() {
        final DecodeBudget budget = DecodeBudget.of(10);

        assertThat(budget.claim(4)).isTrue();
        assertThat(budget.claim(7)).isFalse();
        assertThat(budget.remaining()).isEqualTo(6);
        assertThat(budget.claim(6)).isTrue();
        assertThat(budget.claim(0)).isTrue();
        assertThat(budget.claim(1)).isFalse();
        assertThat(budget.toString()).isEqualTo("DecodeBudget[0 bytes left]");
    }

    @Test
    @DisplayName("negative budgets and claims are refused")
    void refusesNegatives() {
        assertThatThrownBy(() -> DecodeBudget.of(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DecodeBudget.of(1).claim(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the contexts of one fixture share its budget, and a context of its own has a fresh one")
    void contextsShareTheirBudget() {
        final FormatFixture fixture = FormatFixture.in("").build();
        final DecodeBudget shared = fixture.context().decoding();

        assertThat(fixture.context().decoding()).isSameAs(shared);
        assertThat(shared.remaining()).isEqualTo(DecodeBudget.MAX_BYTES);
        assertThat(FormatContext.of(Extensions.none(), ProjectDocuments.none()).decoding().remaining())
                .isEqualTo(DecodeBudget.MAX_BYTES);
    }
}
