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
 * A small XML reader for Maven POMs: elements and their text, nothing else.
 *
 * @remarks
 * POMs need only element nesting and text content. The reader skips the prolog, processing instructions, comments,
 * doctype declarations and attributes, keeps CDATA as text and decodes the five predefined entities and numeric
 * character references. Namespace prefixes are kept in the element name; POMs use the default namespace. A
 * structural error (an unclosed or mismatched element) throws, so a broken POM fails the build by name.
 *
 * @packageDocumentation
 */

/**
 * One XML element.
 *
 * @typedef {object} XmlElement
 * @property {string} name the element name
 * @property {XmlElement[]} children the child elements in document order
 * @property {string} text the element's own text content, entities decoded, not trimmed
 */

/** The predefined entities. */
const ENTITIES = { amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'" };

/**
 * Parses an XML document into its root element.
 *
 * @param {string} source the document
 * @returns {XmlElement} the root element
 * @throws {Error} if the document has no root element or its elements do not nest
 */
export function parseXml(source) {
    const root = { name: "#document", children: [], text: "" };
    const stack = [root];
    let position = 0;
    while (position < source.length) {
        const open = source.indexOf("<", position);
        if (open < 0) {
            stack[stack.length - 1].text += decode(source.slice(position));
            break;
        }
        if (open > position) {
            stack[stack.length - 1].text += decode(source.slice(position, open));
        }
        if (source.startsWith("<!--", open)) {
            position = requireIndex(source, "-->", open) + 3;
        } else if (source.startsWith("<![CDATA[", open)) {
            const close = requireIndex(source, "]]>", open);
            stack[stack.length - 1].text += source.slice(open + 9, close);
            position = close + 3;
        } else if (source.startsWith("<?", open)) {
            position = requireIndex(source, "?>", open) + 2;
        } else if (source.startsWith("<!", open)) {
            position = requireIndex(source, ">", open) + 1;
        } else if (source.startsWith("</", open)) {
            const close = requireIndex(source, ">", open);
            const name = source.slice(open + 2, close).trim();
            const current = stack.pop();
            if (current === root || current.name !== name) {
                throw new Error(`XML: </${name}> does not close <${current.name}>`);
            }
            position = close + 1;
        } else {
            const close = requireIndex(source, ">", open);
            const selfClosing = source[close - 1] === "/";
            const inner = source.slice(open + 1, selfClosing ? close - 1 : close).trim();
            const name = inner.split(/\s/, 1)[0];
            const element = { name, children: [], text: "" };
            stack[stack.length - 1].children.push(element);
            if (!selfClosing) {
                stack.push(element);
            }
            position = close + 1;
        }
    }
    if (stack.length !== 1) {
        throw new Error(`XML: <${stack[stack.length - 1].name}> is never closed`);
    }
    const element = root.children[0];
    if (element === undefined) {
        throw new Error("XML: no root element");
    }
    return element;
}

/**
 * Returns the first child element with the given name.
 *
 * @param {XmlElement | undefined} element the parent, or `undefined`
 * @param {string} name the child's name
 * @returns {XmlElement | undefined} the child, or `undefined` when the parent is absent or has none
 */
export function child(element, name) {
    return element?.children.find((candidate) => candidate.name === name);
}

/**
 * Returns all child elements with the given name.
 *
 * @param {XmlElement | undefined} element the parent, or `undefined`
 * @param {string} name the children's name
 * @returns {XmlElement[]} the children in document order, empty when the parent is absent
 */
export function children(element, name) {
    return element === undefined ? [] : element.children.filter((candidate) => candidate.name === name);
}

/**
 * Returns the trimmed text of the child at the given path, or `undefined` when it is missing or blank.
 *
 * @param {XmlElement | undefined} element the element the path starts at
 * @param {...string} path the names of the elements to descend through
 * @returns {string | undefined} the trimmed text with inner whitespace runs collapsed, or `undefined`
 */
export function textAt(element, ...path) {
    let current = element;
    for (const name of path) {
        current = child(current, name);
    }
    const text = current?.text.replace(/\s+/g, " ").trim();
    return text === undefined || text === "" ? undefined : text;
}

/**
 * Finds the end marker of a construct or fails.
 *
 * @param {string} source the document
 * @param {string} marker the end marker
 * @param {number} from where the construct starts
 * @returns {number} the index of the marker
 * @throws {Error} if the marker does not occur
 */
function requireIndex(source, marker, from) {
    const index = source.indexOf(marker, from);
    if (index < 0) {
        throw new Error(`XML: construct at offset ${from} is never closed`);
    }
    return index;
}

/**
 * Decodes entities and character references in text content.
 *
 * @param {string} text the raw text
 * @returns {string} the decoded text; an unknown entity is kept as written
 */
function decode(text) {
    return text.replace(/&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);/g, (whole, body) => {
        if (body.startsWith("#x")) {
            return String.fromCodePoint(Number.parseInt(body.slice(2), 16));
        }
        if (body.startsWith("#")) {
            return String.fromCodePoint(Number.parseInt(body.slice(1), 10));
        }
        return ENTITIES[body] ?? whole;
    });
}
