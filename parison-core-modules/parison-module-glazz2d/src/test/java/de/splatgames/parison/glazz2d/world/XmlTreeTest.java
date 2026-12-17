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
package de.splatgames.parison.glazz2d.world;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the element tree the chunk files are read and written with.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XmlTreeTest {

    @Test
    @DisplayName("attributes keep their order, comments and text after an element are dropped, and white space is "
            + "no text")
    void readsAndWrites() {
        final XmlTree.Element root = XmlTree.parse(bytes("""
                <?xml version="1.0"?>
                <!-- a comment -->
                <map b="2" a="1">
                  <properties>
                    <property name="x" value="a &lt; b &amp; &quot;c&quot;"/>
                    <property name="text">two
                lines</property>
                  </properties>
                  tail text
                  <layer name="L"><data encoding="csv">1,2</data></layer>
                </map>
                """));

        assertThat(root.attributes).containsExactly(java.util.Map.entry("b", "2"), java.util.Map.entry("a", "1"));
        assertThat(root.properties()).containsEntry("x", "a < b & \"c\"");
        assertThat(new String(XmlTree.write(root), StandardCharsets.UTF_8)).isEqualTo("""
                <?xml version="1.0" encoding="UTF-8"?>
                <map b="2" a="1">
                 <properties>
                  <property name="x" value="a &lt; b &amp; &quot;c&quot;"/>
                  <property name="text">two
                lines</property>
                 </properties>
                 <layer name="L">
                  <data encoding="csv">1,2</data>
                 </layer>
                </map>
                """);
    }

    @Test
    @DisplayName("Python's white space, the no-break and the ideographic space included, is no text")
    void whiteSpaceIsPythons() {
        assertThat(XmlTree.hasContent(" \t\n 　 \u0085")).isFalse();
        assertThat(XmlTree.hasContent(" x ")).isTrue();
        assertThat(XmlTree.hasContent(null)).isFalse();
        assertThat(XmlTree.escape("<a href=\"x\">&'</a>")).isEqualTo("&lt;a href=&quot;x&quot;&gt;&amp;'&lt;/a&gt;");
    }

    @Test
    @DisplayName("a document type, an unclosed element, no root and nesting beyond 64 levels are refused")
    void refusesBadFiles() {
        assertThatThrownBy(() -> XmlTree.parse(bytes("<!DOCTYPE map [<!ENTITY x \"y\">]><map>&x;</map>")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XmlTree.parse(bytes("<map>"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XmlTree.parse(bytes(""))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XmlTree.parse(bytes("<a>".repeat(65) + "</a>".repeat(65))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("64 levels");
        assertThat(XmlTree.parse(bytes("<a>".repeat(64) + "</a>".repeat(64))).tag).isEqualTo("a");
    }

    @FuzzTest(maxDuration = "20s")
    void parsingFailsOnlyWithAMessage(@NotNull final byte[] data) {
        try {
            final XmlTree.Element root = XmlTree.parse(data);
            final XmlTree.Element again = XmlTree.parse(XmlTree.write(root));
            assertThat(again.tag).isEqualTo(root.tag);
            assertThat(again.attributes.keySet()).containsExactlyElementsOf(root.attributes.keySet());
            assertThat(again.children).hasSameSizeAs(root.children);
        } catch (final IllegalArgumentException expected) {
            assertThat(expected.getMessage()).isNotBlank();
        }
    }

    /**
     * Encodes a text.
     *
     * @param text the text
     * @return its UTF-8 bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
