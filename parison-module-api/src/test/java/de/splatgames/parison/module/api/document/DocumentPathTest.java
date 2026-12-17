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
package de.splatgames.parison.module.api.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link DocumentPath}: its text form, escapes, prefixes and refusals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentPathTest {

    @Test
    @DisplayName("writes properties and element ids in the history's form and reads them back")
    void roundTrips() {
        final DocumentPath path = DocumentPath.ROOT.property("entries").element("019a").property("texts")
                .property("ja").property("text");

        assertThat(path).hasToString("/entries/{019a}/texts/ja/text");
        assertThat(DocumentPath.parse("/entries/{019a}/texts/ja/text")).isEqualTo(path);
        assertThat(DocumentPath.parse("")).isEqualTo(DocumentPath.ROOT);
        assertThat(DocumentPath.ROOT.isRoot()).isTrue();
        assertThat(DocumentPath.ROOT).hasToString("");
    }

    @Test
    @DisplayName("escapes tilde, slash and an opening brace of a property, and tilde and slash of an id")
    void escapes() {
        final DocumentPath path = DocumentPath.ROOT.property("a~b/c{d").element("x/y~}z").property("");

        assertThat(path).hasToString("/a~0b~1c~2d/{x~1y~0}z}/");
        assertThat(DocumentPath.parse(path.toString())).isEqualTo(path);
        assertThat(DocumentPath.parse("/日本語/{é}").segments()).containsExactly(
                new DocumentPath.Segment("日本語", false), new DocumentPath.Segment("é", true));
    }

    @Test
    @DisplayName("tells whether a path lies at or below another")
    void prefixes() {
        final DocumentPath entry = DocumentPath.parse("/entries/{1}");

        assertThat(DocumentPath.parse("/entries/{1}/texts").isWithin(entry)).isTrue();
        assertThat(entry.isWithin(entry)).isTrue();
        assertThat(DocumentPath.parse("/entries/{10}").isWithin(entry)).isFalse();
        assertThat(entry.isWithin(DocumentPath.ROOT)).isTrue();
    }

    @Test
    @DisplayName("refuses every text the form does not write")
    void refusesMalformedTexts() {
        for (final String text : List.of("a", "/{x", "/a{b", "/a~", "/a~3", "/{a~2}", "/{")) {
            assertThatThrownBy(() -> DocumentPath.parse(text)).as(text).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> DocumentPath.parse("a")).hasMessage("A path starts with '/'; \"a\" does not");
    }
}
