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
 * A small reader and writer of CSS statements for the stylesheet guard and the scoping rewrite.
 *
 * @remarks
 * It understands as much of CSS as a module stylesheet needs: rules with nested rules and declarations, grouping
 * at-rules whose block holds further statements, at-rules whose block is kept as text (`@keyframes`, `@font-face`,
 * `@property` and the like), and statements ending in `;`. Strings, escapes, brackets and parentheses are honored;
 * comments are dropped, except `/*!` comments, which carry license notices and are kept at the top.
 *
 * @packageDocumentation
 */

/** One statement of a parsed stylesheet or block. */
export type CssNode =
  | {
    /** A declaration, such as `color: red`, or text the reader could not classify. */
    readonly kind: "declaration";
    /** The text without the trailing `;`. */
    readonly text: string;
  }
  | {
    /** A style rule. */
    readonly kind: "rule";
    /** The selector list as written. */
    readonly selector: string;
    /** The declarations and nested statements, in order. */
    readonly children: readonly CssNode[];
  }
  | {
    /** An at-rule. */
    readonly kind: "at";
    /** The name without `@`, as written. */
    readonly name: string;
    /** The text between the name and the block or `;`, trimmed. */
    readonly prelude: string;
    /** The statements of a grouping at-rule's block. */
    readonly children?: readonly CssNode[];
    /** The text of any other at-rule's block. */
    readonly body?: string;
  };

/** A parsed stylesheet. */
export interface ParsedStylesheet {
  /** The `/*!` comments, in order. */
  readonly notices: readonly string[];
  /** The top-level statements. */
  readonly nodes: readonly CssNode[];
}

/**
 * The at-rules whose block holds further statements, parsed recursively; all other blocks are kept as text.
 */
export const GROUPING_AT_RULES: ReadonlySet<string> = new Set(["media", "supports", "container", "layer", "scope",
  "starting-style", "document", "-moz-document"]);

/**
 * Parses a stylesheet.
 *
 * @example
 * ```ts
 * parseStylesheet(".a{color:red;&:hover{color:blue}}").nodes;
 * // [{ kind: "rule", selector: ".a", children: [
 * //   { kind: "declaration", text: "color:red" },
 * //   { kind: "rule", selector: "&:hover", children: [{ kind: "declaration", text: "color:blue" }] }] }]
 * ```
 *
 * @param css - the stylesheet's text
 * @returns the notices and the top-level statements
 * @throws Error if the braces do not balance
 */
export function parseStylesheet(css: string): ParsedStylesheet {
  const notices: string[] = [];
  const text = stripComments(css, notices);
  return { notices, nodes: new Parser(text).parseList(false) };
}

/**
 * Writes statements back as compact CSS.
 *
 * @param stylesheet - the notices and the statements
 * @returns the CSS text
 */
export function serializeStylesheet(stylesheet: ParsedStylesheet): string {
  return stylesheet.notices.join("") + serializeNodes(stylesheet.nodes);
}

/**
 * Writes a list of statements.
 *
 * @param nodes - the statements
 * @returns the CSS text
 */
function serializeNodes(nodes: readonly CssNode[]): string {
  return nodes.map((node) => {
    if (node.kind === "declaration") {
      return `${node.text};`;
    }
    if (node.kind === "rule") {
      return `${node.selector}{${serializeNodes(node.children)}}`;
    }
    const head = node.prelude === "" ? `@${node.name}` : `@${node.name} ${node.prelude}`;
    if (node.children !== undefined) {
      return `${head}{${serializeNodes(node.children)}}`;
    }
    return node.body === undefined ? `${head};` : `${head}{${node.body}}`;
  }).join("");
}

/**
 * A recursive-descent reader of statements and blocks.
 */
class Parser {
  /** The text without comments. */
  private readonly text: string;

  /** The read position. */
  private position = 0;

  /**
   * Creates a parser.
   *
   * @param text - the stylesheet without comments
   */
  constructor(text: string) {
    this.text = text;
  }

  /**
   * Reads statements up to the end of the text or, inside a block, up to its closing brace.
   *
   * @param inBlock - whether a closing brace ends the list
   * @returns the statements
   * @throws Error if the braces do not balance
   */
  parseList(inBlock: boolean): CssNode[] {
    const nodes: CssNode[] = [];
    for (;;) {
      const start = this.position;
      const end = this.scanPrelude();
      const prelude = this.text.slice(start, end).trim();
      const terminator = this.text[end];
      if (terminator === undefined) {
        if (inBlock) {
          throw new Error("The stylesheet has an unclosed block.");
        }
        if (prelude.length > 0) {
          throw new Error(`The stylesheet ends inside "${prelude}".`);
        }
        return nodes;
      }
      if (terminator === "{" && /^--[^:]*:/.test(prelude)) {
        // A custom property whose value holds a block: the declaration runs to the next top-level `;` or `}`.
        this.position = this.skipDeclaration(start);
        nodes.push({ kind: "declaration", text: this.text.slice(start, this.position).trim() });
        if (this.text[this.position] === ";") {
          this.position++;
        }
        continue;
      }
      this.position = end + 1;
      if (terminator === "}") {
        if (!inBlock) {
          throw new Error("The stylesheet has an unmatched closing brace.");
        }
        if (prelude.length > 0) {
          nodes.push(this.statement(prelude));
        }
        return nodes;
      }
      if (terminator === ";") {
        if (prelude.length > 0) {
          nodes.push(this.statement(prelude));
        }
        continue;
      }
      if (prelude.startsWith("@")) {
        const [name, rest] = splitAtRule(prelude);
        if (GROUPING_AT_RULES.has(name.toLowerCase())) {
          nodes.push({ kind: "at", name, prelude: rest, children: this.parseList(true) });
        } else {
          nodes.push({ kind: "at", name, prelude: rest, body: this.readBody() });
        }
      } else {
        nodes.push({ kind: "rule", selector: prelude, children: this.parseList(true) });
      }
    }
  }

  /**
   * Classifies a statement that ended in `;` or at a block's end.
   *
   * @param prelude - the trimmed text
   * @returns an at-rule statement or a declaration
   */
  private statement(prelude: string): CssNode {
    if (prelude.startsWith("@")) {
      const [name, rest] = splitAtRule(prelude);
      return { kind: "at", name, prelude: rest };
    }
    return { kind: "declaration", text: prelude };
  }

  /**
   * Finds the end of a prelude: the next `{`, `;` or `}` outside strings, brackets and parentheses.
   *
   * @returns the index of the terminator, or the text's length
   */
  private scanPrelude(): number {
    let parens = 0;
    for (let index = this.position; index < this.text.length; index++) {
      const char = this.text[index];
      if (char === "\\") {
        index++;
      } else if (char === "\"" || char === "'") {
        index = skipString(this.text, index);
      } else if (char === "(" || char === "[") {
        parens++;
      } else if (char === ")" || char === "]") {
        parens--;
      } else if (parens <= 0 && (char === "{" || char === ";" || char === "}")) {
        return index;
      }
    }
    return this.text.length;
  }

  /**
   * Finds the end of a declaration whose value may hold balanced blocks.
   *
   * @param start - where the declaration starts
   * @returns the index of the `;` or `}` that ends it, or the text's length
   */
  private skipDeclaration(start: number): number {
    let depth = 0;
    for (let index = start; index < this.text.length; index++) {
      const char = this.text[index];
      if (char === "\\") {
        index++;
      } else if (char === "\"" || char === "'") {
        index = skipString(this.text, index);
      } else if (char === "{" || char === "(" || char === "[") {
        depth++;
      } else if (char === ")" || char === "]") {
        depth--;
      } else if (char === "}") {
        if (depth === 0) {
          return index;
        }
        depth--;
      } else if (char === ";" && depth === 0) {
        return index;
      }
    }
    return this.text.length;
  }

  /**
   * Reads a block's text up to its matching closing brace, which is consumed.
   *
   * @returns the text between the braces
   * @throws Error if the block is not closed
   */
  private readBody(): string {
    let depth = 1;
    const start = this.position;
    for (let index = this.position; index < this.text.length; index++) {
      const char = this.text[index];
      if (char === "\\") {
        index++;
      } else if (char === "\"" || char === "'") {
        index = skipString(this.text, index);
      } else if (char === "{") {
        depth++;
      } else if (char === "}") {
        depth--;
        if (depth === 0) {
          this.position = index + 1;
          return this.text.slice(start, index);
        }
      }
    }
    throw new Error("The stylesheet has an unclosed block.");
  }
}

/**
 * Splits an at-rule prelude into its name and the rest.
 *
 * @param prelude - the prelude, starting with `@`
 * @returns the name without `@`, and the trimmed rest
 */
function splitAtRule(prelude: string): [string, string] {
  const match = /^@([-\w]+)/.exec(prelude);
  const name = match?.[1] ?? "";
  return [name, prelude.slice(name.length + 1).trim()];
}

/**
 * Removes the comments of a stylesheet, keeping strings intact and collecting the `/*!` comments.
 *
 * @param css - the stylesheet
 * @param notices - the list the `/*!` comments are appended to
 * @returns the stylesheet without comments
 */
function stripComments(css: string, notices: string[]): string {
  let result = "";
  for (let index = 0; index < css.length; index++) {
    const char = css[index];
    if (char === "\\") {
      result += css.slice(index, index + 2);
      index++;
    } else if (char === "\"" || char === "'") {
      const end = skipString(css, index);
      result += css.slice(index, end + 1);
      index = end;
    } else if (char === "/" && css[index + 1] === "*") {
      const end = css.indexOf("*/", index + 2);
      const stop = end === -1 ? css.length : end + 2;
      if (css[index + 2] === "!") {
        notices.push(css.slice(index, stop));
      }
      index = stop - 1;
      result += " ";
    } else {
      result += char;
    }
  }
  return result;
}

/**
 * Splits text at a separator that is not inside strings, brackets or parentheses.
 *
 * @param text - the text
 * @param separator - one character
 * @returns the trimmed, non-empty parts
 */
export function splitTopLevel(text: string, separator: string): string[] {
  const parts: string[] = [];
  let parens = 0;
  let start = 0;
  for (let index = 0; index < text.length; index++) {
    const char = text[index];
    if (char === "\\") {
      index++;
    } else if (char === "\"" || char === "'") {
      index = skipString(text, index);
    } else if (char === "(" || char === "[") {
      parens++;
    } else if (char === ")" || char === "]") {
      parens--;
    } else if (char === separator && parens === 0) {
      parts.push(text.slice(start, index));
      start = index + 1;
    }
  }
  parts.push(text.slice(start));
  return parts.map((part) => part.trim()).filter((part) => part.length > 0);
}

/**
 * Skips a quoted string.
 *
 * @param text - the text
 * @param start - the index of the opening quote
 * @returns the index of the closing quote, or the last index if the string is not closed
 */
export function skipString(text: string, start: number): number {
  const quote = text[start];
  for (let index = start + 1; index < text.length; index++) {
    if (text[index] === "\\") {
      index++;
    } else if (text[index] === quote) {
      return index;
    }
  }
  return text.length - 1;
}

/**
 * Skips to the character that closes a bracket or parenthesis, honoring nesting, strings and escapes.
 *
 * @param text - the text
 * @param start - the index of the opening `(` or `[`
 * @returns the index of the matching closing character, or the last index if there is none
 */
export function skipGroup(text: string, start: number): number {
  let depth = 0;
  for (let index = start; index < text.length; index++) {
    const char = text[index];
    if (char === "\\") {
      index++;
    } else if (char === "\"" || char === "'") {
      index = skipString(text, index);
    } else if (char === "(" || char === "[") {
      depth++;
    } else if (char === ")" || char === "]") {
      depth--;
      if (depth === 0) {
        return index;
      }
    }
  }
  return text.length - 1;
}

/**
 * Returns the property names of a block's declarations, lower-cased except for custom properties.
 *
 * @param nodes - the block's statements
 * @returns the names in order
 */
export function declarationNames(nodes: readonly CssNode[]): string[] {
  return declarations(nodes).map(([name]) => name);
}

/**
 * Returns the declarations of a block as name and value pairs, the names lower-cased except for custom properties.
 *
 * @param nodes - the block's statements
 * @returns the pairs in order
 */
export function declarations(nodes: readonly CssNode[]): [string, string][] {
  const pairs: [string, string][] = [];
  for (const node of nodes) {
    if (node.kind !== "declaration") {
      continue;
    }
    const colon = node.text.indexOf(":");
    if (colon > 0) {
      const name = node.text.slice(0, colon).trim();
      pairs.push([name.startsWith("--") ? name : name.toLowerCase(), node.text.slice(colon + 1).trim()]);
    }
  }
  return pairs;
}

/**
 * Parses the text of a block kept as text, such as a `@font-face` body, into statements.
 *
 * @param body - the text between the braces, without comments
 * @returns the statements
 * @throws Error if the braces do not balance
 */
export function parseBlock(body: string): CssNode[] {
  return new Parser(`${body}}`).parseList(true);
}

/**
 * Splits a complex selector into its compounds and the combinators between them.
 *
 * @param selector - the selector
 * @returns the compounds, and `combinators[i]` the combinator after `compounds[i]`: `" "`, `">"`, `"+"` or `"~"`
 */
export function splitComplex(selector: string): { readonly compounds: string[]; readonly combinators: string[] } {
  const compounds: string[] = [];
  const combinators: string[] = [];
  let current = "";
  let index = 0;
  while (index < selector.length) {
    const char = selector[index] ?? "";
    if (char === "\\") {
      current += selector.slice(index, index + 2);
      index += 2;
    } else if (char === "\"" || char === "'") {
      const end = skipString(selector, index);
      current += selector.slice(index, end + 1);
      index = end + 1;
    } else if (char === "(" || char === "[") {
      const end = skipGroup(selector, index);
      current += selector.slice(index, end + 1);
      index = end + 1;
    } else if (/\s/.test(char) || char === ">" || char === "+" || char === "~") {
      let combinator = " ";
      while (index < selector.length && /[\s>+~]/.test(selector[index] ?? "")) {
        if (selector[index] !== " " && !/\s/.test(selector[index] ?? "")) {
          combinator = selector[index] ?? " ";
        }
        index++;
      }
      if (index < selector.length) {
        compounds.push(current);
        combinators.push(combinator);
        current = "";
      }
    } else {
      current += char;
      index++;
    }
  }
  compounds.push(current);
  return { compounds, combinators };
}
