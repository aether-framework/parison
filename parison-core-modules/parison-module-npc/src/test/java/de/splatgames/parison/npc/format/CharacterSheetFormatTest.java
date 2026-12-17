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

package de.splatgames.parison.npc.format;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Holds the readable character sheet to what a person may open in a browser: one self-contained HTML file, images
 * inline, every text a person typed escaped, and nothing the cast keeps out of exports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterSheetFormatTest {

    /**
     * The format under test.
     */
    private static final CharacterSheetFormat FORMAT = new CharacterSheetFormat();

    /**
     * Matches every tag of the sheet.
     */
    private static final Pattern TAG = Pattern.compile("<(/?)([a-zA-Z][a-zA-Z0-9]*)");

    /**
     * The only elements a sheet is built of.
     */
    private static final List<String> ELEMENTS = List.of("html", "head", "meta", "title", "style", "body", "main",
            "header", "h1", "h2", "h3", "p", "section", "dl", "dt", "dd", "ul", "ol", "li", "img", "figure",
            "figcaption", "table", "thead", "tbody", "tr", "th", "td", "code", "pre", "span", "small", "footer");

    @Test
    @DisplayName("control characters, which the project's texts refuse anyway, never reach a sheet")
    void controls() {
        assertThat(Html.text("a\u0000b\u001Bc\u007Fd")).isEqualTo("a\uFFFDb\uFFFDc\uFFFDd");
        assertThat(Html.text("line\nnext\ttab")).isEqualTo("line\nnext\ttab");
        assertThat(Html.text("<&>\"'")).isEqualTo("&lt;&amp;&gt;&quot;&#39;");
    }

    @Test
    @DisplayName("the sheet is one HTML file that cannot be read back")
    void declared() {
        assertThat(FORMAT.name()).isEqualTo("sheet");
        assertThat(FORMAT.canRead()).isFalse();
        assertThat(FORMAT.shape()).isEqualTo(ExportShape.file("character.html"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<script>alert(1)</script>",
        "\"><img src=x onerror=alert(2)>",
        "'><svg onload=alert(3)>",
        "</style><script>alert(4)</script>",
        "</title><iframe src=javascript:alert(5)>",
        "&lt;script&gt; & <!-- --> ]]>   <a href=\"javascript:alert(6)\">x</a>"})
    @DisplayName("hostile text anywhere in the project shows as text and never as markup")
    void escapes(@NotNull final String hostile) {
        final String html = sheet(hostile);

        final Matcher tags = TAG.matcher(html);
        while (tags.find()) {
            assertThat(ELEMENTS).as("element <%s> in %s", tags.group(2), hostile)
                    .contains(tags.group(2).toLowerCase(Locale.ROOT));
        }
        assertThat(html.toLowerCase(Locale.ROOT)).doesNotContain("<script", "<svg", "<iframe", "<a ",
                " onerror=\"", " onload=\"");
        assertThat(html).doesNotContain(hostile);
        assertThat(html).contains(Html.text(hostile));
        for (final String image : List.of(html.split("<img ")).subList(1, html.split("<img ").length)) {
            assertThat(image).startsWith("src=\"data:image/");
        }
    }

    @Test
    @DisplayName("the sheet allows no script, no outside request and no frame")
    void policy() {
        final String html = sheet("Mira");

        assertThat(html).startsWith("<!DOCTYPE html>\n<html lang=\"en\">");
        assertThat(html).contains("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; "
                + "img-src data:; style-src 'unsafe-inline'\">");
        assertThat(html).contains("<meta charset=\"utf-8\">");
    }

    @Test
    @DisplayName("portraits and the baked sheet are inline images")
    void inlineImages() {
        final String html = sheet("Mira");

        assertThat(html).contains("src=\"data:image/png;base64," + Base64.getEncoder()
                .encodeToString(ExportProject.png(8)) + "\"");
        assertThat(html.split("src=\"data:image/png;base64,", -1)).as("portrait and sheet").hasSize(3);
    }

    @Test
    @DisplayName("fields the cast keeps out of exports, and fields it does not know, never reach the sheet")
    void noSecrets() {
        assertThat(sheet("Mira")).doesNotContain(ExportProject.SECRET).doesNotContain("unknown");
    }

    @Test
    @DisplayName("a project without images, translations or a cast still gives a sheet")
    void bare() {
        final FileSet files = FORMAT.write(ExportProject.tom(), FormatContext.empty());

        assertThat(files.text("character.html")).contains("<h1>tom</h1>").endsWith("</html>\n");
    }

    @Test
    @DisplayName("homes and stops are named by their object and map, never by the object's id")
    void placesByName() {
        final String html = sheet("Mira");

        assertThat(html).contains("<li>Market stall – Village</li>")
                .contains("<td>arrive by 08:00</td><td>Market stall – Village</td>")
                .doesNotContain("<code>shop</code>");
    }

    @Test
    @DisplayName("a place whose object is gone, or has no name, still reads as words")
    void placesGoneOrUnnamed() {
        final List<ProjectDocument<?>> documents = ExportProject.documents("Mira");

        assertThat(FORMAT.write(ExportProject.mira("Mira"), ExportProject.context("Mira", documents,
                ExportProject.places(Map.of()))).text("character.html"))
                .contains("<li>A place that no longer exists</li>").doesNotContain("<code>shop</code>");
        assertThat(FORMAT.write(ExportProject.mira("Mira"), ExportProject.context("Mira", documents,
                ExportProject.places(Map.of("shop", " ")))).text("character.html"))
                .contains("<li>The place at 3,4 – Village</li>");
    }

    @Test
    @DisplayName("without the maps a place shows its object's id, so nothing is left out")
    void placesWithoutMaps() {
        final List<ProjectDocument<?>> documents = ExportProject.documents("Mira");

        assertThat(FORMAT.write(ExportProject.mira("Mira"), ExportProject.context("Mira", documents, null))
                .text("character.html")).contains("<li><code>shop</code></li>");
    }

    @Test
    @DisplayName("long words and ids wrap inside the page instead of running past its edge")
    void wraps() {
        final String html = sheet("Mira");

        assertThat(html).contains("overflow-wrap: anywhere").contains("table-layout: fixed");
        assertThat(sheet("x".repeat(200))).endsWith("</html>\n");
    }

    @Test
    @DisplayName("Mira's sheet is written exactly as its golden file, images aside")
    void golden() throws IOException {
        final String html = sheet("Mira").replaceAll("data:image/png;base64,[A-Za-z0-9+/=]*", "data:image/png;base64,");

        assertThat(html).isEqualTo(resource("/format/mira.html"));
    }

    /**
     * Writes Mira's sheet in a project whose every typed text is the given one.
     *
     * @param text the text
     * @return the HTML
     */
    @NotNull
    private static String sheet(@NotNull final String text) {
        final List<ProjectDocument<?>> documents = ExportProject.documents(text);
        return Objects.requireNonNull(FORMAT.write(ExportProject.mira(text), ExportProject.context(text, documents))
                .text("character.html"));
    }

    /**
     * Reads a test resource.
     *
     * @param name the resource's path
     * @return the text
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static String resource(@NotNull final String name) throws IOException {
        try (InputStream in = Objects.requireNonNull(CharacterSheetFormatTest.class.getResourceAsStream(name),
                name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
