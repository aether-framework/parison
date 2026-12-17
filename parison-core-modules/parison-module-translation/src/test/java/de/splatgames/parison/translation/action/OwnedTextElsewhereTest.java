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

package de.splatgames.parison.translation.action;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Tests that no second row is made for a text a table out of the person's reach already holds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextElsewhereTest {

    /**
     * The module that owns the text.
     */
    @NotNull
    private static final ModuleId OWNER = ModuleId.of("test.stage");

    /**
     * Creates the test class.
     */
    OwnedTextElsewhereTest() {
        // Nothing to initialize.
    }

    /**
     * Types a text whose slot has a row somewhere else.
     *
     * @param held where the row is
     */
    @ParameterizedTest
    @EnumSource(value = HeldElsewhere.class, names = "NOWHERE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("a text whose row is out of reach is refused with its words, and nothing is written")
    void refused(@NotNull final HeldElsewhere held) {
        final ActionRunResult<OwnedTextResult> result = run().elsewhere(held).run(request());

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
        assertThat(result.failure()).contains("\"Wait for me.\"", "nothing was stored");
        if (held == HeldElsewhere.HIDDEN) {
            assertThat(result.failure()).contains("Ask someone").doesNotContainIgnoringCase("table", "hidden",
                    "deleted", "exist");
        }
    }

    @Test
    @DisplayName("a text without a row anywhere gets one")
    void stored() {
        final ActionRunResult<OwnedTextResult> result = run().run(request());

        assertThat(result.failed()).isFalse();
        assertThat(result.edits()).isNotEmpty();
    }

    /**
     * Returns a run of the action for the owner's module in a project without a table.
     *
     * @return the run
     */
    @NotNull
    private static ActionRun<OwnedText, OwnedTextResult> run() {
        return ModuleTester.of(TranslationModule.class).action(OwnedText.ACTION).calledBy(OWNER);
    }

    /**
     * Returns the request that types the text.
     *
     * @return the request
     */
    @NotNull
    private static OwnedText request() {
        return OwnedText.ensure(DocumentRef.of("019a0000-0000-7000-8000-0000000000aa"), OWNER, "harbor", "Stage",
                Map.of("s.a.text", "Wait for me."));
    }
}
