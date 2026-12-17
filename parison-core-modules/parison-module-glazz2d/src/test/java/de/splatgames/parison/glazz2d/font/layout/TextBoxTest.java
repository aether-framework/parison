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

package de.splatgames.parison.glazz2d.font.layout;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.glazz2d.font.BmFont;
import de.splatgames.parison.glazz2d.font.TestFonts;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link UiSettings} and {@link TextBox}: a real game's dialog settings give the box the game draws, markup
 * takes no room, and settings that cannot be read give a sentence, never an exception.
 *
 * @author Erik Pförtner
 */
final class TextBoxTest {

    /**
     * Creates the test.
     */
    TextBoxTest() {
        // Nothing to set up.
    }

    /**
     * The dialog of a 480 pixel view with margin 6, padding 12 by 10, height 64 and 13 pixel lines is 444 pixels
     * wide and shows 3 lines.
     */
    @Test
    void readsTheGamesBox() {
        final UiSettings ui = UiSettings.read("ui/ui.json", TestFonts.resource("starely-ui.json")).result()
                .orElseThrow();
        final BmFont font = TestFonts.starely();

        assertThat(ui.font()).isEqualTo("font.fnt");
        assertThat(ui.box(font)).isEqualTo(new TextBox(444, 3));
        assertThat(ui.withViewWidth(320).box(font)).isEqualTo(new TextBox(284, 3));
    }

    /**
     * Markup is not drawn, so it takes no room; a placeholder is measured as written.
     */
    @Test
    void leavesMarkupOut() {
        final BmFont font = TestFonts.starely();
        final TextBox box = new TextBox(font.width("Hello"), 1);

        assertThat(box.fit("[b]Hello[/b]", font, Locale.ENGLISH).lines()).containsExactly("Hello");
        assertThat(box.fit("[color=#ff0000]Hello[/color]", font, Locale.ENGLISH).overflows()).isFalse();
        final int placeholder = font.width("${name}");
        assertThat(new TextBox(placeholder, 1).fit("${name}", font, Locale.ENGLISH).lines())
                .containsExactly("${name}");
        assertThat(new TextBox(placeholder - 1, 1).fit("${name}", font, Locale.ENGLISH).overflows()).isTrue();
    }

    /**
     * Settings that are not JSON, lack the dialog, or hold a wrong number give an error naming the file.
     */
    @Test
    void reportsUnreadableSettings() {
        assertThat(error("{")).startsWith("ui/ui.json").contains("JSON");
        assertThat(error("[]")).contains("object");
        assertThat(error("{\"font\":{\"file\":\"f.fnt\"}}")).contains("dialog");
        assertThat(error("{\"dialog\":{\"height\":\"tall\"},\"font\":{\"file\":\"f.fnt\"}}")).contains("height");
        assertThat(error("{\"dialog\":{\"height\":64,\"margin\":-1},\"font\":{\"file\":\"f.fnt\"}}"))
                .contains("margin");
        assertThat(error("{\"dialog\":{\"height\":64,\"line_height\":0},\"font\":{\"file\":\"f.fnt\"}}"))
                .contains("line_height");
        assertThat(error("{\"dialog\":{\"height\":64}}")).contains("font");
    }

    /**
     * Reads settings that must fail.
     *
     * @param json the settings
     * @return the error
     */
    @NotNull
    private static String error(@NotNull final String json) {
        final DataResult<UiSettings> read = UiSettings.read("ui/ui.json", json.getBytes(StandardCharsets.UTF_8));
        assertThat(read.result()).isEmpty();
        return read.error().orElseThrow();
    }
}
