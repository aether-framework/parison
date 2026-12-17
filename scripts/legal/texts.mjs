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

/**
 * License and notice texts: normalization, keys for grouping equal texts, and copyright lines.
 *
 * @packageDocumentation
 */

import { createHash } from "node:crypto";

/**
 * Normalizes a text for display: line breaks become LF, trailing whitespace of each line and blank lines at both ends
 * are removed. The words stay exactly as written.
 *
 * @param {string} text the text as read
 * @returns {string} the normalized text
 */
export function normalizeText(text) {
    return text.replace(/\r\n?/g, "\n")
        .split("\n")
        .map((line) => line.replace(/[ \t\f\v]+$/, ""))
        .join("\n")
        .replace(/^\n+/, "")
        .replace(/\n+$/, "");
}

/**
 * Returns the grouping key of a text: the SHA-256 of its words, so two copies that differ only in line wrapping or
 * indentation share one key.
 *
 * @param {string} prefix the key prefix, `license` or `notice`
 * @param {string} text the text
 * @returns {string} the key, `<prefix>-` followed by 16 hexadecimal digits
 */
export function textKey(prefix, text) {
    const words = text.replace(/\s+/g, " ").trim();
    return `${prefix}-${createHash("sha256").update(words, "utf8").digest("hex").slice(0, 16)}`;
}

/**
 * Finds the copyright lines of a text: lines that start with "Copyright", "(c)" or "©", without the canonical
 * templates' placeholders and without lettered list items that merely start with "(c)".
 *
 * @param {string} text the text
 * @returns {string[]} the distinct lines, trimmed, in order, at most eight
 */
export function copyrightLines(text) {
    const lines = [];
    for (const raw of text.replace(/\r\n?/g, "\n").split("\n")) {
        const line = raw.replace(/^[\s*#/]+/, "").trim();
        if (!/^(copyright\b|\(c\)|©)/i.test(line)) {
            continue;
        }
        // A bare "(c)" also letters list items, such as the conditions of the Apache License 2.0; it only counts
        // when the line names a year or the word copyright.
        if (/^\(c\)/i.test(line) && !/\b(1[89]|20)\d\d\b|copyright/i.test(line)) {
            continue;
        }
        if (/<year>|\[yyyy]|\[year]|<owner>|\[name of copyright owner]|\{yyyy}|\{name of copyright owner}|copyright notice|copyright holders?\b|copyright license|copyright \(c\) <|copyright and license/i
            .test(line)) {
            continue;
        }
        if (line.length < 12 || line.length > 200 || lines.includes(line)) {
            continue;
        }
        lines.push(line);
        if (lines.length === 8) {
            break;
        }
    }
    return lines;
}
