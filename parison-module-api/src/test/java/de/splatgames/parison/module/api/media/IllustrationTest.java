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

package de.splatgames.parison.module.api.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the check of illustration files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class IllustrationTest {

    /**
     * A still picture named {@code sign}.
     */
    private static final IllustrationDefinition STILL = new IllustrationDefinition("sign", List.of());

    /**
     * A scene that lets the layer {@code pin} appear.
     */
    private static final IllustrationDefinition SCENE = new IllustrationDefinition("place", List.of(
            new SceneStep(SceneStep.Kind.LAYER_IN, "pin", null, SceneStep.LAYER_MILLIS)));

    /**
     * The opening tag of a valid file.
     */
    private static final String OPEN = "<svg xmlns=\"http://www.w3.org/2000/svg\" "
            + "xmlns:xlink=\"http://www.w3.org/1999/xlink\" viewBox=\"0 0 160 100\">";

    /**
     * The message every refusal starts with.
     */
    private static final String REFUSED = "The illustration META-INF/parison/illustrations/sign.svg contains ";

    @Test
    @DisplayName("keeps shapes, layers and clip references, drops titles, descriptions and XML attributes")
    void keepsWhatIsDrawn() {
        final Illustration illustration = Illustration.check(SCENE, bytes(OPEN
                + "<title>A map</title><desc>with a <g>pin</g></desc>"
                + "<defs><clipPath id=\"c\"><rect width=\"10\" height=\"10\"/></clipPath></defs>"
                + "<g data-layer=\"wash\" xml:space=\"preserve\"><rect width=\"160\" height=\"100\" fill=\"#000\" "
                + "opacity=\"0.4\" clip-path=\"url(#c)\"/></g>"
                + "<g data-layer=\"accent\" data-scene=\"pin\"><circle r=\"2\" cx=\"4\"/></g>"
                + "<!-- a comment --></svg>"));

        final Illustration.Element root = illustration.root();
        assertThat(root.name()).isEqualTo("svg");
        assertThat(root.attributes()).containsExactly(Map.entry("viewBox", "0 0 160 100"));
        assertThat(root.children()).extracting(Illustration.Element::name).containsExactly("defs", "g", "g");
        final Illustration.Element wash = root.children().get(1);
        assertThat(wash.attributes()).containsExactly(Map.entry("data-layer", "wash"));
        assertThat(wash.children().getFirst().attributes()).containsEntry("clip-path", "url(#c)");
        final Illustration.Element pin = root.children().get(2);
        assertThat(pin.children().getFirst().attributes()).containsExactly(Map.entry("cx", "4"),
                Map.entry("r", "2"));
        assertThat(illustration.layers()).containsExactly("pin");
        assertThat(illustration.definition()).isSameAs(SCENE);
        assertThat(illustration.size()).isPositive();
        assertThat(illustration.toString()).isEqualTo("Illustration[place, " + illustration.size()
                + " bytes, 1 steps]");
    }

    @Test
    @DisplayName("accepts a file of exactly 24 KiB and refuses one byte more")
    void limitsTheSize() {
        final String head = OPEN + "<g data-layer=\"ink\"><path d=\"M0 0h1\"/></g><!--";
        final String tail = "--></svg>";
        final String padding = "x".repeat(Illustration.MAX_BYTES - head.length() - tail.length());

        assertThat(Illustration.check(STILL, bytes(head + padding + tail)).size()).isEqualTo(24 * 1024);
        assertThatThrownBy(() -> Illustration.check(STILL, bytes(head + padding + "x" + tail)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The illustration META-INF/parison/illustrations/sign.svg is 24577 bytes; an "
                        + "illustration has at most 24576 bytes");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "<text>Hi</text>",
        "<g data-layer=\"ink\">words</g>",
        "<script>alert(1)</script>",
        "<style>rect{}</style>",
        "<image href=\"#x\"/>",
        "<symbol id=\"s\"/>",
        "<foreignObject/>",
        "<a href=\"#x\"/>",
        "<linearGradient id=\"g\"/>",
        "<animate/>",
        "<svg/>",
        "<g data-layer=\"ink\" onclick=\"x()\"/>",
        "<g data-layer=\"ink\" class=\"fixed\"/>",
        "<g data-layer=\"ink\" style=\"fill:red\"/>",
        "<g data-layer=\"ink\" data-secret=\"1\"/>",
        "<g data-layer=\"red\"/>",
        "<g data-layer=\"ink\" data-scene=\"Pin\"/>",
        "<g data-layer=\"ink\" data-scene=\"pin\"/><g data-layer=\"ink\" data-scene=\"pin\"/>",
        "<g data-layer=\"ink\"><path href=\"#a\"/></g>",
        "<g data-layer=\"ink\"><path xlink:href=\"#a\"/></g>",
        "<g data-layer=\"ink\"><rect fill=\"url(https://example.com/a)\"/></g>",
        "<g data-layer=\"ink\"><rect fill=\"javascript:x\"/></g>",
        "<g data-layer=\"ink\"><rect fill=\"@import x\"/></g>",
        "<mask id=\"m\"><rect width=\"9\" height=\"9\" fill=\"\\75rl(/api/v1/me)\"/></mask>",
        "<g data-layer=\"ink\" mask=\"\\75 rl(https://example.org/x.png)\"><rect width=\"9\"/></g>",
        "<g data-layer=\"ink\"><rect fill=\"u\\rl(https://example.org/x.png)\"/></g>",
        "<clipPath id=\"c\"><rect data-scene=\"pin\" width=\"9\" height=\"9\"/></clipPath>",
        "<defs><mask id=\"m\"><g data-scene=\"pin\"><rect width=\"9\"/></g></mask></defs>",
        "<rect width=\"4\" height=\"4\"/>",
        "<h:p xmlns:h=\"http://www.w3.org/1999/xhtml\"/>",
        "<g data-layer=\"ink\" xmlns:e=\"urn:editor\" e:id=\"1\"/>",
    })
    @DisplayName("refuses content an illustration may not have")
    void refuses(@NotNull final String content) {
        assertThatThrownBy(() -> Illustration.check(STILL, bytes(OPEN + content + "</svg>")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The illustration META-INF/parison/illustrations/sign.svg contains ");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 0 10\"></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10\"></svg>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1e999 10\"></svg>",
        "<g xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\"></g>",
        "<svg viewBox=\"0 0 10 10\"></svg>",
        "<?xml-stylesheet href=\"x.css\"?><svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1 1\"></svg>",
        "<!DOCTYPE svg [<!ENTITY a \"b\">]><svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1 1\"></svg>",
    })
    @DisplayName("refuses a root without a valid viewBox, a foreign root, processing instructions and entities")
    void refusesTheRoot(@NotNull final String file) {
        assertThatThrownBy(() -> Illustration.check(STILL, bytes(file)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The illustration META-INF/parison/illustrations/sign.svg ");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "<g data-layer=\"ink\"><h:script xmlns:h=\"http://www.w3.org/1999/xhtml\">alert(1)</h:script></g>",
        "<g data-layer=\"ink\"><svg:script xmlns:svg=\"http://www.w3.org/2000/svg\">alert(1)</svg:script></g>",
        "<g data-layer=\"ink\" xmlns=\"http://www.w3.org/1999/xhtml\"><img src=\"x\" onerror=\"x()\"/></g>",
        "<g data-layer=\"ink\"><m:math xmlns:m=\"http://www.w3.org/1998/Math/MathML\"/></g>",
    })
    @DisplayName("refuses switching to a foreign namespace, and script under any prefix")
    void refusesNamespaceSwitching(@NotNull final String content) {
        assertThatThrownBy(() -> Illustration.check(STILL, bytes(OPEN + content + "</svg>")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith(REFUSED);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "<g data-layer=\"ink\"><animate attributeName=\"href\" to=\"javascript:alert(1)\"/></g>",
        "<g data-layer=\"ink\"><set attributeName=\"href\" to=\"https://example.com\"/></g>",
        "<g data-layer=\"ink\"><animateTransform attributeName=\"transform\"/></g>",
        "<g data-layer=\"ink\"><animateMotion path=\"M0 0\"/></g>",
        "<g data-layer=\"ink\"><discard/></g>",
    })
    @DisplayName("refuses every animation element, which could rewrite an attribute such as href")
    void refusesAnimation(@NotNull final String content) {
        assertThatThrownBy(() -> Illustration.check(STILL, bytes(OPEN + content + "</svg>")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith(REFUSED + "the element <");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "<g data-layer=\"ink\"><use href=\"https://example.com/x.svg#a\"/></g>",
        "<g data-layer=\"ink\"><use xlink:href=\"data:image/svg+xml,%3Csvg%3E\"/></g>",
        "<defs><path id=\"p\" d=\"M0 0h1\"/></defs><g data-layer=\"ink\"><use href=\"#p\"/></g>",
        "<g data-layer=\"ink\"><use/></g>",
    })
    @DisplayName("refuses use, whether it points outside the file, at a data URL or into the file")
    void refusesUse(@NotNull final String content) {
        assertThatThrownBy(() -> Illustration.check(STILL, bytes(OPEN + content + "</svg>")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith(REFUSED + "the element <use>");
    }

    @Test
    @DisplayName("refuses a file that is not XML, and a scene whose layer is missing from the file")
    void refusesBrokenFilesAndMissingLayers() {
        assertThatThrownBy(() -> Illustration.check(STILL, bytes("<svg")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The illustration META-INF/parison/illustrations/sign.svg is not "
                        + "well-formed XML: ");
        assertThatThrownBy(() -> Illustration.check(SCENE, bytes(OPEN + "<g data-layer=\"ink\"/></svg>")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The scene of illustration place names the layer pin, but "
                        + "META-INF/parison/illustrations/place.svg has no element with data-scene=\"pin\"; add the "
                        + "attribute to the element the step moves");
        assertThatThrownBy(() -> Illustration.check(null, new byte[0])).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Illustration.check(STILL, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("shapes inside definitions, clip paths and masks need no color role")
    void referencedShapesNeedNoRole() {
        final Illustration illustration = Illustration.check(STILL, bytes(OPEN
                + "<mask id=\"m\"><rect width=\"1\" height=\"1\" fill=\"#fff\"/></mask>"
                + "<g data-layer=\"ink\" mask=\"url(#m)\"><g><circle r=\"3\"/></g></g></svg>"));

        assertThat(illustration.root().children()).extracting(Illustration.Element::name)
                .containsExactly("mask", "g");
    }

    @FuzzTest(maxDuration = "30s")
    void checkingNeverFailsOtherwiseAndKeepsOnlyAllowedElements(@NotNull final byte[] data) {
        final Illustration illustration;
        try {
            illustration = Illustration.check(STILL, data);
        } catch (final IllegalArgumentException refused) {
            assertThat(refused.getMessage()).contains("META-INF/parison/illustrations/sign.svg");
            return;
        }
        final Deque<Illustration.Element> open = new ArrayDeque<>(List.of(illustration.root()));
        while (!open.isEmpty()) {
            final Illustration.Element element = open.pop();
            assertThat(element.name()).isIn("svg", "g", "defs", "path", "rect", "circle", "ellipse", "line",
                    "polyline", "polygon", "clipPath", "mask");
            for (final Map.Entry<String, String> attribute : element.attributes().entrySet()) {
                assertThat(attribute.getKey().toLowerCase(java.util.Locale.ROOT)).doesNotStartWith("on")
                        .isNotIn("class", "style", "href");
                assertThat(attribute.getValue().toLowerCase(java.util.Locale.ROOT)).doesNotContain("javascript:");
            }
            open.addAll(element.children());
        }
    }

    /**
     * Encodes a text as the bytes of a file.
     *
     * @param text the text
     * @return its UTF-8 bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
