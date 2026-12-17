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

package de.splatgames.parison.translation.table.owned;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.translation.AsideRows;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests which rows {@link ActiveRows} calls in use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ActiveRowsTest {

    @Test
    @DisplayName("a row of a person and a row of a living document are in use, a row of a trashed document is not")
    void decides() {
        final TranslationTable table = AsideRows.aside(AsideRows.owned(Fixtures.stateful(), Fixtures.START_ID, false),
                Fixtures.QUIT_ID);

        assertThat(table.entries()).extracting(ActiveRows::isActive).containsExactly(true, false, true);
        assertThat(ActiveRows.of(table)).containsExactly(table.entries().getFirst(), table.entries().getLast());
    }

    @Test
    @DisplayName("the table in use keeps its languages and review, and is the table itself when nothing is aside")
    void narrowsTheTable() {
        final TranslationTable table = Fixtures.stateful();
        final TranslationTable aside = AsideRows.aside(table, Fixtures.QUIT_ID);

        assertThat(ActiveRows.only(table)).isSameAs(table);
        assertThat(ActiveRows.only(aside)).isEqualTo(table.withEntries(
                List.of(table.entries().getFirst(), table.entries().getLast())));
        assertThat(aside.entries()).as("the table itself keeps every row").hasSize(3);
    }
}
