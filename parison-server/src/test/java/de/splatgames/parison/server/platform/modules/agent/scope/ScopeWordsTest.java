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

package de.splatgames.parison.server.platform.modules.agent.scope;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link ScopeWords}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScopeWordsTest {

    @Test
    @DisplayName("a language tag reads as the language's name with its tag; anything else is quoted as it is")
    void values() {
        assertThat(ScopeWords.value("ja")).isEqualTo("Japanese (ja)");
        assertThat(ScopeWords.value("de")).isEqualTo("German (de)");
        assertThat(ScopeWords.value("pt-BR")).isEqualTo("Portuguese (Brazil) (pt-BR)");
        assertThat(ScopeWords.value("night")).isEqualTo("“night”");
        assertThat(ScopeWords.value("Ground layer")).isEqualTo("“Ground layer”");
        assertThat(ScopeWords.value("")).isEqualTo("“”");
    }

    @Test
    @DisplayName("several values read as a list in words")
    void lists() {
        assertThat(ScopeWords.values(List.of())).isEqualTo("no value");
        assertThat(ScopeWords.values(List.of("ja"))).isEqualTo("Japanese (ja)");
        assertThat(ScopeWords.values(List.of("ja", "ko"))).isEqualTo("Japanese (ja) and Korean (ko)");
        assertThat(ScopeWords.values(List.of("de", "ja", "ko")))
                .isEqualTo("German (de), Japanese (ja) and Korean (ko)");
    }
}
