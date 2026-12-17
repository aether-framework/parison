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
package de.splatgames.parison.module.api.tool.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how the text a client sends becomes a prompt's argument record, including random and hostile input: a decode
 * either gives the record the text describes or refuses with a message for the person, never anything else.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PromptArgumentsTest {

    /**
     * The seeds of the random inputs.
     */
    private static final int SEEDS = 500;

    @Test
    @DisplayName("describes the arguments in record order, optional ones as not required")
    void describes() {
        assertThat(PromptArguments.describe(Review.class)).containsExactly(
                new PromptArguments.Argument("table", "Id of the table", true),
                new PromptArguments.Argument("language", "Language code", true),
                new PromptArguments.Argument("focus", "What to look at first", false));
    }

    @Test
    @DisplayName("decodes required and optional arguments; a blank optional one is empty")
    void decodes() {
        assertThat(PromptArguments.decode(Review.class, Map.of("table", "t1", "language", "ja")))
                .isEqualTo(new Review("t1", "ja", Optional.empty()));
        assertThat(PromptArguments.decode(Review.class, Map.of("table", "t1", "language", "ja", "focus", "  ")))
                .isEqualTo(new Review("t1", "ja", Optional.empty()));
        assertThat(PromptArguments.decode(Review.class, Map.of("table", "t1", "language", "ja", "focus", "names")))
                .isEqualTo(new Review("t1", "ja", Optional.of("names")));
    }

    @Test
    @DisplayName("refuses a missing or blank required argument, an unknown one, a too long one and a refused record")
    void refuses() {
        assertThatThrownBy(() -> PromptArguments.decode(Review.class, Map.of("table", "t1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The argument language is required: Language code");
        assertThatThrownBy(() -> PromptArguments.decode(Review.class, Map.of("table", " ", "language", "ja")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("The argument table is required");
        assertThatThrownBy(() -> PromptArguments.decode(Review.class, Map.of("table", "t1", "language", "ja",
                "langauge", "de"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The prompt has no argument \"langauge\"; its arguments are [focus, language, table]");
        assertThatThrownBy(() -> PromptArguments.decode(Review.class, Map.of("table", "x".repeat(10_001),
                "language", "ja"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The argument table has 10001 characters; the most are 10000");
        assertThatThrownBy(() -> PromptArguments.decode(Checked.class, Map.of("code", "toolong")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The arguments are not accepted: A code has two letters");
    }

    @Test
    @DisplayName("random argument maps decode to exactly the record they describe or are refused")
    void randomInput() {
        final String[] names = {"table", "language", "focus", "other", ""};
        final String[] texts = {"", " ", "t1", "ja", "\u0000", "日本語", "a\nb", "x".repeat(10_000),
            "x".repeat(10_001)};
        for (int seed = 0; seed < SEEDS; seed++) {
            final Random random = new Random(seed);
            final Map<String, String> arguments = new HashMap<>();
            final int count = random.nextInt(5);
            for (int index = 0; index < count; index++) {
                arguments.put(names[random.nextInt(names.length)], texts[random.nextInt(texts.length)]);
            }
            final Review decoded;
            try {
                decoded = PromptArguments.decode(Review.class, arguments);
            } catch (final IllegalArgumentException refused) {
                assertThat(refused.getMessage()).as("seed %d", seed).isNotBlank();
                continue;
            }
            assertThat(decoded.table()).as("seed %d", seed).isEqualTo(arguments.get("table")).isNotBlank();
            assertThat(decoded.language()).as("seed %d", seed).isEqualTo(arguments.get("language")).isNotBlank();
            final String focus = arguments.get("focus");
            assertThat(decoded.focus()).as("seed %d", seed)
                    .isEqualTo(focus == null || focus.isBlank() ? Optional.empty() : Optional.of(focus));
            assertThat(arguments.keySet()).as("seed %d", seed).isSubsetOf(List.of("table", "language", "focus"));
            assertThat(arguments.values()).as("seed %d", seed)
                    .allSatisfy(value -> assertThat(value.length()).isLessThanOrEqualTo(PromptArguments.MAX_LENGTH));
        }
    }

    /**
     * Arguments of a review prompt.
     *
     * @param table    the table
     * @param language the language
     * @param focus    what to look at first
     */
    public record Review(@ToolField("Id of the table") @NotNull String table,
                         @ToolField("Language code") @NotNull String language,
                         @ToolField("What to look at first") @NotNull Optional<String> focus) {
    }

    /**
     * Arguments whose record checks its values.
     *
     * @param code a two-letter code
     */
    public record Checked(@ToolField("A two-letter code") @NotNull String code) {

        /**
         * Checks the code.
         *
         * @throws IllegalArgumentException if the code is not two letters
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Checked {
            if (Objects.requireNonNull(code, "code").length() != 2) {
                throw new IllegalArgumentException("A code has two letters");
            }
        }
    }
}
