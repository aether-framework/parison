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

package de.splatgames.parison.module.api.template;

import java.util.ArrayDeque;
import java.util.Deque;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Estimates how deeply a YAML text nests before a parser reads it, so a text that nests far deeper than any template
 * is refused with a problem instead of exhausting the stack of the parser, which descends one level per collection.
 *
 * <p>The estimate counts, at each point of the text, the open flow collections (<code>[</code> and
 * <code>&#123;</code>) outside quoted scalars and comments, the block indentation levels, and the {@code - } and
 * {@code ? } markers that open a collection on the same line as their parent's. These are the ways a text can nest
 * cheaply, one or two characters a level; it may count a little more than the parser nests on unusual texts, which is
 * harmless at a bound far above what a template needs. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class YamlNesting {

    /**
     * The deepest nesting a template text may have. A template of the deepest folder tree needs about forty levels.
     */
    static final int MAX = 200;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private YamlNesting() {
    }

    /**
     * Finds where a text first nests deeper than {@link #MAX}.
     *
     * @param text the text
     * @return the line and column, both counted from 1, or {@code null} if the text stays within the bound
     */
    @Nullable
    static int[] beyond(@NotNull final String text) {
        final Deque<Integer> indents = new ArrayDeque<>();
        int flow = 0;
        char quote = 0;
        final String[] lines = text.split("\r\n|\r|\n", -1);
        for (int index = 0; index < lines.length; index++) {
            final String line = lines[index];
            int at = 0;
            int markers = 0;
            char previous = 0;
            if (quote == 0 && flow == 0) {
                while (at < line.length() && line.charAt(at) == ' ') {
                    at++;
                }
                if (at == line.length() || line.charAt(at) == '#') {
                    continue;
                }
                while (!indents.isEmpty() && indents.peek() > at) {
                    indents.pop();
                }
                if (indents.isEmpty() || indents.peek() < at) {
                    indents.push(at);
                    if (indents.size() > MAX) {
                        return new int[] {index + 1, at + 1};
                    }
                }
                while (at < line.length() && (line.charAt(at) == '-' || line.charAt(at) == '?')
                        && (at + 1 == line.length() || line.charAt(at + 1) == ' ')) {
                    markers++;
                    if (indents.size() + markers > MAX) {
                        return new int[] {index + 1, at + 1};
                    }
                    at += 2;
                    while (at < line.length() && line.charAt(at) == ' ') {
                        at++;
                    }
                }
            }
            for (; at < line.length(); at++) {
                final char c = line.charAt(at);
                if (quote == '\'') {
                    if (c == '\'') {
                        if (at + 1 < line.length() && line.charAt(at + 1) == '\'') {
                            at++;
                        } else {
                            quote = 0;
                            previous = c;
                        }
                    }
                    continue;
                }
                if (quote == '"') {
                    if (c == '\\') {
                        at++;
                    } else if (c == '"') {
                        quote = 0;
                        previous = c;
                    }
                    continue;
                }
                if (c == ' ' || c == '\t') {
                    continue;
                }
                if (c == '#' && (at == 0 || line.charAt(at - 1) == ' ' || line.charAt(at - 1) == '\t')) {
                    break;
                }
                final boolean starts = previous == 0 || "[{,:-?".indexOf(previous) >= 0;
                if ((c == '[' || c == '{') && (flow > 0 || starts)) {
                    flow++;
                    if (indents.size() + markers + flow > MAX) {
                        return new int[] {index + 1, at + 1};
                    }
                } else if ((c == ']' || c == '}') && flow > 0) {
                    flow--;
                } else if ((c == '\'' || c == '"') && starts) {
                    quote = c;
                }
                previous = c;
            }
        }
        return null;
    }
}
