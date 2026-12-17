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

import org.jetbrains.annotations.NotNull;

/**
 * Escapes text for the readable character sheet.
 *
 * <p>Everything a sheet shows of a character is text people typed, so every piece of it passes through
 * {@link #text(String)} before it reaches the page: markup characters become entities, and control characters that
 * have no place in a page become the replacement character.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Html {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private Html() {
    }

    /**
     * Escapes text for an element's content or a quoted attribute value.
     *
     * @param text the text
     * @return the text with {@code & < > " '} as entities and control characters other than line feed and tab
     *         replaced by {@code U+FFFD}
     */
    @NotNull
    static String text(@NotNull final String text) {
        final StringBuilder escaped = new StringBuilder(text.length() + 16);
        for (int index = 0; index < text.length(); index++) {
            final char each = text.charAt(index);
            switch (each) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                case '\n', '\t' -> escaped.append(each);
                default -> escaped.append(Character.isISOControl(each) ? '�' : each);
            }
        }
        return escaped.toString();
    }
}
