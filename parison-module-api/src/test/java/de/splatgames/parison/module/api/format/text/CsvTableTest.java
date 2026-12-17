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

package de.splatgames.parison.module.api.format.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Tests writing and reading RFC 4180 tables with {@link CsvTable}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CsvTableTest {

    @Test
    @DisplayName("writes CR LF after every row and quotes only fields that need it")
    void writesRows() {
        final String text = CsvTable.write(List.of(
                List.of("key", "en", "note"),
                List.of("a,b", "say \"hi\"", "line\nbreak"),
                List.of("plain", "", "cr\ronly"),
                List.of("﻿bom", " spaced ", "=1+1")));

        assertThat(text).isEqualTo("key,en,note\r\n"
                + "\"a,b\",\"say \"\"hi\"\"\",\"line\nbreak\"\r\n"
                + "plain,,\"cr\ronly\"\r\n"
                + "\"﻿bom\", spaced ,=1+1\r\n");
        assertThat(CsvTable.write(List.of())).isEmpty();
    }

    @Test
    @DisplayName("reads what it writes")
    void readsWhatItWrites() {
        final List<List<String>> rows = List.of(List.of("a,b", "say \"hi\"", "x\r\ny"), List.of(""),
                List.of("", ""), List.of("﻿"));

        assertThat(CsvTable.parse(CsvTable.write(rows)).result()).hasValue(rows);
    }

    @Test
    @DisplayName("accepts LF and CR line breaks, a missing final break, a byte order mark and empty lines")
    void acceptsVariations() {
        assertThat(CsvTable.parse("﻿a,b\nc,d").result()).hasValue(List.of(List.of("a", "b"), List.of("c", "d")));
        assertThat(CsvTable.parse("a\rb\r").result()).hasValue(List.of(List.of("a"), List.of("b")));
        assertThat(CsvTable.parse("a\r\n\r\nb\r\n").result())
                .hasValue(List.of(List.of("a"), List.of(""), List.of("b")));
        assertThat(CsvTable.parse("a,").result()).hasValue(List.of(List.of("a", "")));
        assertThat(CsvTable.parse("\"\"").result()).hasValue(List.of(List.of("")));
        assertThat(CsvTable.parse("").result()).hasValue(List.of());
    }

    @Test
    @DisplayName("returns unmodifiable rows")
    void returnsUnmodifiableRows() {
        final List<List<String>> rows = CsvTable.parse("a").result().orElseThrow();

        assertThatThrownBy(() -> rows.getFirst().add("b")).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "'\"a\"b'           | Line 1, column 4: text after the closing quote of a field",
        "'x\n\"open'        | Line 2, column 1: the quoted field starting here never ends",
        "'\"a\nb\"c'        | Line 2, column 3: text after the closing quote of a field",
    })
    @DisplayName("reports malformed text with line and column")
    void reportsMalformedText(@NotNull final String text, @NotNull final String message) {
        assertThat(CsvTable.parse(text.replace("\\n", "\n")).error()).hasValue(message);
    }

    @Test
    @DisplayName("reports a quote inside an unquoted field with what to do")
    void reportsQuoteInUnquotedField() {
        assertThat(CsvTable.parse("a,b\"c").error()).hasValue("Line 1, column 4: a quote inside an unquoted field; "
                + "enclose the field in quotes and double the quote");
    }

    @Test
    @DisplayName("rejects empty rows and null when writing")
    void rejectsInvalidRows() {
        assertThatThrownBy(() -> CsvTable.write(List.of(List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Row 1 has no fields");
        assertThatThrownBy(() -> CsvTable.write(null)).hasMessage("rows");
        assertThatThrownBy(() -> CsvTable.parse(null)).hasMessage("text");
    }
}
