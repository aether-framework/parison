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
 * The stylesheet guard: a module's CSS may style the module's own elements, never the page.
 *
 * @remarks
 * A module stylesheet is inserted into the shell's document, so a rule for `body`, `*`, `:root` or a bare element
 * restyles the whole application, and a `@keyframes` or `@font-face` of a name the shell uses replaces the shell's.
 * The preset scopes every selector to the module's elements anyway; the guard reports the rules that were written
 * for the page, so the author learns of them instead of finding them silently inert.
 *
 * What passes:
 *
 * - rules whose every selector is tied to the module's markup (see {@link isScopedSelector}), also inside `@media`,
 *   `@supports`, `@container`, `@starting-style` and layers, and nested rules inside such rules;
 * - `@scope` blocks whose root selectors are tied to the module's markup;
 * - Tailwind's own top-level `@layer properties`: only the rule for `*, ::before, ::after, ::backdrop`, optionally
 *   inside `@supports`, setting only `--tw-*` custom properties;
 * - named global definitions whose name starts with the module's prefix, {@link moduleNamePrefix}: `@keyframes`, the
 *   family of a `@font-face`, `@counter-style`, `@font-feature-values` and `@font-palette-values` (as
 *   `--<prefix>…`); `@property` for the prefix or for Tailwind's `--tw-*`; and `@keyframes` of the four animations
 *   Tailwind's theme defines (`spin`, `ping`, `pulse`, `bounce`), which are the same as the shell's;
 * - `@layer` order statements and `@charset`.
 *
 * Everything else is reported: rules for elements, `*`, `:root`, `html`, `body`, `#root`, attributes or
 * pseudo-elements alone, `@import`, `@namespace`, `@page` and unknown at-rules.
 *
 * @packageDocumentation
 */

import { moduleScopeClass } from "../contracts/bundle.ts";
import { isScopedBy, scopeCondition } from "./cssScope.ts";
import type { CssNode } from "./cssSyntax.ts";
import {
  declarations,
  parseBlock,
  parseStylesheet,
  skipGroup,
  skipString,
  splitComplex,
  splitTopLevel,
} from "./cssSyntax.ts";

/** The statement at-rules (ending in `;`) that pass. */
const HARMLESS_STATEMENTS: ReadonlySet<string> = new Set(["layer", "charset"]);

/** The at-rules whose children are checked as ordinary statements. */
const CONDITIONAL_AT_RULES: ReadonlySet<string> = new Set(["media", "supports", "container", "layer",
  "starting-style", "document", "-moz-document"]);

/** The animations Tailwind's theme defines; a module compiles them exactly as the shell does. */
const TAILWIND_KEYFRAMES: ReadonlySet<string> = new Set(["spin", "ping", "pulse", "bounce"]);

/** The selector list of Tailwind's `@layer properties` rule, without blanks and with legacy pseudo-elements. */
const PROPERTIES_SELECTOR = "*,:before,:after,::backdrop";

/** The functional pseudo-classes whose arguments are alternatives of the compound itself. */
const MATCHES_ANY = /^:(?:is|where|matches|-webkit-any|-moz-any)\($/i;

/** Ids that belong to the shell's own document and never to a module. */
const SHELL_IDS: ReadonlySet<string> = new Set(["root"]);

/**
 * Returns the prefix every global CSS name of a module starts with: its scope class followed by `-`.
 *
 * @example
 * ```ts
 * moduleNamePrefix("acme.tilemap"); // "pm-acme--tilemap-"
 * ```
 *
 * @param moduleId - the module id
 * @returns the prefix
 * @throws Error if `moduleId` is not a module id
 */
export function moduleNamePrefix(moduleId: string): string {
  return `${moduleScopeClass(moduleId)}-`;
}

/**
 * Checks a stylesheet for rules that reach outside the module and for global names without the module's prefix.
 *
 * @example
 * ```ts
 * checkStylesheet(".tilemap-grid td{padding:0}", "acme.tilemap"); // []
 * checkStylesheet("body{margin:0}", "acme.tilemap"); // ['the rule for "body" selects elements outside the module']
 * checkStylesheet("@keyframes fade{}", "acme.tilemap");
 * // ['@keyframes "fade" must start with "pm-acme--tilemap-", so it cannot replace one of the shell\'s']
 * ```
 *
 * @param css - the stylesheet's text, as compiled from one source file or as built
 * @param moduleId - the id of the module the stylesheet belongs to
 * @param options - `scoped: true` checks a stylesheet after the scoping rewrite: every selector must then carry the
 *   module's scope condition, and `@layer properties` is an ordinary layer
 * @returns one message per offending rule or at-rule, in order; empty when the stylesheet passes
 * @throws Error if the stylesheet's braces do not balance or `moduleId` is not a module id
 */
export function checkStylesheet(css: string, moduleId: string, options: CheckOptions = {}): string[] {
  const problems: string[] = [];
  const context: Context = {
    prefix: moduleNamePrefix(moduleId),
    condition: options.scoped === true ? scopeCondition(moduleId) : undefined,
    problems,
  };
  checkNodes(parseStylesheet(css).nodes, context, { topLevel: true, parent: undefined });
  return problems;
}

/** The options of {@link checkStylesheet}. */
export interface CheckOptions {
  /**
   * Whether the stylesheet has passed the scoping rewrite, as a built stylesheet has.
   *
   * @defaultValue false
   */
  readonly scoped?: boolean;
}

/** What the checks of one stylesheet share. */
interface Context {
  /** The prefix of the module's global names. */
  readonly prefix: string;
  /** The scope condition every selector must carry, for a scoped stylesheet. */
  readonly condition: string | undefined;
  /** The messages found so far. */
  readonly problems: string[];
}

/** Where a list of statements stands. */
interface Position {
  /** Whether the statements are at the top level of the stylesheet. */
  readonly topLevel: boolean;
  /**
   * Whether the enclosing style rule is tied to the module, for nested rules; `undefined` outside style rules.
   */
  readonly parent: boolean | undefined;
}

/**
 * Checks a list of statements.
 *
 * @param nodes - the statements
 * @param context - the stylesheet's context
 * @param position - where the statements stand
 */
function checkNodes(nodes: readonly CssNode[], context: Context, position: Position): void {
  for (const node of nodes) {
    if (node.kind === "declaration") {
      continue;
    }
    if (node.kind === "rule") {
      if (context.condition !== undefined) {
        checkScopedRule(node.selector, context.condition, context.problems);
        checkNodes(node.children, context, { topLevel: false, parent: true });
        continue;
      }
      const scoped = checkRule(node.selector, position.parent, context.problems);
      checkNodes(node.children, context, { topLevel: false, parent: scoped });
      continue;
    }
    checkAtRule(node, context, position);
  }
}

/**
 * Checks one at-rule.
 *
 * @param node - the at-rule
 * @param context - the stylesheet's context
 * @param position - where the at-rule stands
 */
function checkAtRule(node: CssNode & { readonly kind: "at" }, context: Context, position: Position): void {
  const name = node.name.toLowerCase();
  if (node.children === undefined && node.body === undefined) {
    if (!HARMLESS_STATEMENTS.has(name)) {
      context.problems.push(`@${name} is not allowed in a module stylesheet`);
    }
    return;
  }
  if (node.children !== undefined) {
    if (name === "layer" && position.topLevel && node.prelude === "properties" && context.condition === undefined) {
      checkPropertiesLayer(node.children, context.problems, false);
    } else if (name === "scope") {
      checkScope(node, context, position);
    } else if (CONDITIONAL_AT_RULES.has(name)) {
      checkNodes(node.children, context, { topLevel: false, parent: position.parent });
    } else {
      context.problems.push(`@${name} is not allowed in a module stylesheet`);
    }
    return;
  }
  checkNamedDefinition(name, node.prelude, node.body ?? "", context);
}

/**
 * Checks a `@scope` block: its root selectors must be tied to the module. Every element its rules match lies inside
 * a root, so the rules themselves pass.
 *
 * @param node - the at-rule
 * @param context - the stylesheet's context
 * @param position - where the at-rule stands
 */
function checkScope(node: CssNode & { readonly kind: "at" }, context: Context, position: Position): void {
  const prelude = node.prelude;
  const start = prelude.startsWith("(") ? prelude.slice(1, skipGroup(prelude, 0)) : "";
  const roots = splitTopLevel(start, ",");
  if (roots.length === 0 && position.parent === true) {
    return;
  }
  if (roots.length === 0 || !roots.every((root) => isScopedSelector(root, position.parent))) {
    context.problems.push(`@scope ${prelude} has a root outside the module; its root must be one of the module's `
      + "elements");
  }
}

/**
 * Checks the name of a global definition against the module's prefix.
 *
 * @param name - the at-rule's lower-cased name
 * @param prelude - its prelude
 * @param body - its block's text
 * @param context - the stylesheet's context
 */
function checkNamedDefinition(name: string, prelude: string, body: string, context: Context): void {
  const prefix = context.prefix;
  const unquoted = unquote(prelude);
  const fail = (what: string): void => {
    context.problems.push(`${what} must start with "${prefix}", so it cannot replace one of the shell's`);
  };
  switch (name) {
    case "keyframes":
    case "-webkit-keyframes":
      if (!unquoted.startsWith(prefix) && !TAILWIND_KEYFRAMES.has(unquoted)) {
        fail(`@${name} "${unquoted}"`);
      }
      return;
    case "font-face": {
      const family = declarations(parseBlock(body)).find(([property]) => property === "font-family")?.[1];
      if (family === undefined || !unquote(family).startsWith(prefix)) {
        fail(`the @font-face family "${family === undefined ? "" : unquote(family)}"`);
      }
      return;
    }
    case "counter-style":
      if (!unquoted.startsWith(prefix)) {
        fail(`@counter-style "${unquoted}"`);
      }
      return;
    case "font-feature-values":
      for (const family of splitTopLevel(prelude, ",").map(unquote)) {
        if (!family.startsWith(prefix)) {
          fail(`the @font-feature-values family "${family}"`);
        }
      }
      return;
    case "font-palette-values":
      if (!unquoted.startsWith(`--${prefix}`)) {
        context.problems.push(`@font-palette-values "${unquoted}" must start with "--${prefix}", so it cannot replace `
          + "one of the shell's");
      }
      return;
    case "property":
      if (!unquoted.startsWith("--tw-") && !unquoted.startsWith(`--${prefix}`)) {
        context.problems.push(`@property "${unquoted}" must start with "--${prefix}", so it cannot replace one of the `
          + "shell's");
      }
      return;
    default:
      context.problems.push(`@${name} is not allowed in a module stylesheet`);
  }
}

/**
 * Removes the quotes around a name and trims it.
 *
 * @param text - the name, quoted or not
 * @returns the bare name
 */
function unquote(text: string): string {
  const trimmed = text.trim();
  return /^(["']).*\1$/s.test(trimmed) ? trimmed.slice(1, -1) : trimmed;
}

/**
 * Checks Tailwind's `@layer properties`: the one rule for `*, ::before, ::after, ::backdrop`, possibly inside
 * `@supports`, setting only `--tw-*` custom properties.
 *
 * @param nodes - the layer's statements
 * @param problems - the list the messages are appended to
 * @param inSupports - whether the statements lie inside `@supports`
 */
function checkPropertiesLayer(nodes: readonly CssNode[], problems: string[], inSupports: boolean): void {
  for (const node of nodes) {
    if (node.kind === "declaration") {
      continue;
    }
    if (node.kind === "at") {
      if (!inSupports && node.name.toLowerCase() === "supports" && node.children !== undefined) {
        checkPropertiesLayer(node.children, problems, true);
      } else {
        problems.push(`@${node.name} is not allowed in @layer properties`);
      }
      continue;
    }
    const selector = node.selector.replace(/\s+/g, "").replace(/::(before|after)/gi, ":$1").toLowerCase();
    if (selector !== PROPERTIES_SELECTOR) {
      problems.push(`@layer properties has a rule for "${node.selector}"; only Tailwind's rule for `
        + "\"*, ::before, ::after, ::backdrop\" may stand there");
      continue;
    }
    for (const child of node.children) {
      if (child.kind !== "declaration") {
        problems.push(`@layer properties nests a rule in "${node.selector}"`);
      }
    }
    for (const [property] of declarations(node.children)) {
      if (!property.startsWith("--tw-")) {
        problems.push(`@layer properties sets "${property}" for "${node.selector}"; only --tw-* properties may be set there`);
      }
    }
  }
}

/**
 * Checks that every selector of a rule in a scoped stylesheet carries the scope condition.
 *
 * @param selectorList - the selector list as written
 * @param condition - the scope condition
 * @param problems - the list the messages are appended to
 */
function checkScopedRule(selectorList: string, condition: string, problems: string[]): void {
  for (const selector of splitTopLevel(selectorList, ",")) {
    if (!isScopedBy(selector, condition)) {
      problems.push(`the rule for "${selector}" is not scoped to the module; it reached the bundle without passing the `
        + "preset's stylesheet rewrite, for example from a plugin that emits CSS");
    }
  }
}

/**
 * Checks the selector list of one rule.
 *
 * @param selectorList - the selector list as written
 * @param parent - whether the enclosing rule is tied to the module, for a nested rule; `undefined` at the top
 * @param problems - the list the messages are appended to
 * @returns whether every selector of the list is tied to the module
 */
function checkRule(selectorList: string, parent: boolean | undefined, problems: string[]): boolean {
  let scoped = true;
  for (const selector of splitTopLevel(selectorList, ",")) {
    if (!isScopedSelector(selector, parent)) {
      scoped = false;
      if (parent !== false) {
        problems.push(`the rule for "${selector}" selects elements outside the module`);
      }
    }
  }
  return scoped;
}

/**
 * Tells whether a complex selector only matches elements inside the module's markup.
 *
 * @remarks
 * A compound is *anchored* when it carries a class or an id (other than the shell's `#root`), an `&` whose parent
 * rule is anchored, or an `:is()`/`:where()` whose every argument is itself scoped. Arguments of `:not()`, `:has()`,
 * `:nth-child(… of …)` and other pseudo-classes never anchor: they do not restrict where the subject lies.
 *
 * A selector is scoped when an anchored compound is the subject, or is followed by a descendant or child
 * combinator: then the subject is the anchored element or lies inside it, and a later `+` or `~` stays inside it
 * too. A sibling combinator straight after the anchored compound leaves it (`.a ~ *`).
 *
 * A nested selector that has no `&` is relative to its parent rule, as if it started with `& `.
 *
 * @example
 * ```ts
 * isScopedSelector(".grid > td");          // true
 * isScopedSelector(":is(.grid, body)");    // false: body is not tied to the module
 * isScopedSelector("body:has(.grid)");     // false: :has() does not anchor
 * isScopedSelector(".grid ~ *");           // false: a sibling of the module's element
 * isScopedSelector(":root:has(&)", true);  // false: the subject is the root
 * ```
 *
 * @param selector - one complex selector
 * @param parent - for a nested selector, whether its parent rule is anchored; `undefined` for a top-level selector
 * @returns `true` if the selector only matches elements inside the module's markup
 */
export function isScopedSelector(selector: string, parent?: boolean): boolean {
  let text = selector.trim();
  if (parent !== undefined && !containsNesting(text)) {
    text = /^[>+~]/.test(text) ? `&${text}` : `& ${text}`;
  }
  return isScopedComplex(text, parent === true);
}

/**
 * Tells whether a complex selector, taken as written, only matches elements inside the module's markup.
 *
 * @param selector - one complex selector
 * @param nestingAnchored - whether `&` stands for an anchored parent
 * @returns `true` if an anchored compound is the subject or is followed by a descendant or child combinator
 */
function isScopedComplex(selector: string, nestingAnchored: boolean): boolean {
  const { compounds, combinators } = splitComplex(selector);
  for (let index = 0; index < compounds.length; index++) {
    const next = combinators[index];
    if ((next === undefined || next === " " || next === ">") && isAnchored(compounds[index] ?? "", nestingAnchored)) {
      return true;
    }
  }
  return false;
}

/**
 * Tells whether a selector contains the nesting selector `&` outside strings and attribute selectors.
 *
 * @param selector - the selector
 * @returns `true` if it contains `&`
 */
function containsNesting(selector: string): boolean {
  for (let index = 0; index < selector.length; index++) {
    const char = selector[index];
    if (char === "\\") {
      index++;
    } else if (char === "\"" || char === "'") {
      index = skipString(selector, index);
    } else if (char === "[") {
      index = skipGroup(selector, index);
    } else if (char === "&") {
      return true;
    }
  }
  return false;
}

/**
 * Tells whether a compound selector is tied to the module's markup.
 *
 * @param compound - one compound selector
 * @param nestingAnchored - whether `&` stands for an anchored parent
 * @returns `true` if the compound carries an anchor
 */
function isAnchored(compound: string, nestingAnchored: boolean): boolean {
  for (let index = 0; index < compound.length; index++) {
    const char = compound[index];
    if (char === "\\") {
      index++;
    } else if (char === "\"" || char === "'") {
      index = skipString(compound, index);
    } else if (char === "[") {
      index = skipGroup(compound, index);
    } else if (char === "(") {
      const end = skipGroup(compound, index);
      const name = /:[-\w]+\($/.exec(compound.slice(0, index + 1))?.[0] ?? "";
      if (MATCHES_ANY.test(name)) {
        const alternatives = splitTopLevel(compound.slice(index + 1, end), ",");
        if (alternatives.length > 0
          && alternatives.every((alternative) => isScopedComplex(alternative, nestingAnchored))) {
          return true;
        }
      }
      index = end;
    } else if (char === "&") {
      if (nestingAnchored) {
        return true;
      }
    } else if ((char === "." || char === "#") && isIdentifierStart(compound, index + 1)) {
      if (char === "." || !SHELL_IDS.has(readIdentifier(compound, index + 1))) {
        return true;
      }
    }
  }
  return false;
}

/**
 * Reads an identifier that starts at a position, without unescaping it.
 *
 * @param text - the text
 * @param start - the position
 * @returns the identifier's text
 */
function readIdentifier(text: string, start: number): string {
  let end = start;
  while (end < text.length && (/[\w-]/.test(text[end] ?? "") || (text.charCodeAt(end) > 0x7f))) {
    end++;
  }
  return text.slice(start, end);
}

/**
 * Tells whether an identifier starts at a position: a letter, `_`, `-`, an escape or a non-ASCII character.
 *
 * @param text - the text
 * @param index - the position
 * @returns `true` if an identifier starts there
 */
function isIdentifierStart(text: string, index: number): boolean {
  const char = text[index];
  return char !== undefined && (/[A-Za-z_\-\\]/.test(char) || char.charCodeAt(0) > 0x7f);
}
