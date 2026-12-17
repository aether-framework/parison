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
 * The scoping rewrite: every rule of a module stylesheet matches only inside the module's scope element.
 *
 * @remarks
 * The shell and a module compile Tailwind's utilities separately, so both stylesheets carry rules such as `.hidden`
 * and `.md\:flex`. They have the same specificity and the module's sheet comes later, so without scoping a module's
 * `.hidden` would beat the shell's `md:flex` on the shell's own elements. Appending
 * `:where(.<scope>, .<scope> *)` to every selector restricts each rule to the module's scope element and its
 * descendants, and `:where` adds no specificity, so inside the module the cascade is unchanged.
 *
 * @packageDocumentation
 */

import { moduleScopeClass } from "../contracts/bundle.ts";
import type { CssNode } from "./cssSyntax.ts";
import {
  parseStylesheet,
  serializeStylesheet,
  skipGroup,
  skipString,
  splitComplex,
  splitTopLevel,
} from "./cssSyntax.ts";

/** The legacy pseudo-elements, which CSS still writes with one colon. */
const LEGACY_PSEUDO_ELEMENTS = /^:(?:before|after|first-line|first-letter)(?![-\w(])/i;

/**
 * Returns the condition appended to every selector of a module's stylesheet.
 *
 * @example
 * ```ts
 * scopeCondition("acme.tilemap"); // ":where(.pm-acme--tilemap,.pm-acme--tilemap *)"
 * ```
 *
 * @param moduleId - the module id
 * @returns the `:where()` pseudo-class
 * @throws Error if `moduleId` is not a module id
 */
export function scopeCondition(moduleId: string): string {
  const scope = moduleScopeClass(moduleId);
  return `:where(.${scope},.${scope} *)`;
}

/**
 * Rewrites a stylesheet so that every rule matches only inside the module's scope element.
 *
 * @remarks
 * Every selector of every style rule, nested rules and rules inside at-rules included, gets
 * {@link scopeCondition} at the end of its last compound, before a trailing pseudo-element. Blocks that hold no
 * selectors, such as `@keyframes` and `@font-face`, are kept as they are. Comments are dropped, except `/*!`
 * notices, which move to the top.
 *
 * @example
 * ```ts
 * scopeStylesheet(".hidden{display:none}.a::before{content:''}", "acme.tilemap");
 * // ".hidden:where(.pm-acme--tilemap,.pm-acme--tilemap *){display:none}"
 * // + ".a:where(.pm-acme--tilemap,.pm-acme--tilemap *)::before{content:''}"
 * ```
 *
 * @param css - the stylesheet's text
 * @param moduleId - the module id
 * @returns the scoped stylesheet
 * @throws Error if the braces do not balance or `moduleId` is not a module id
 */
export function scopeStylesheet(css: string, moduleId: string): string {
  const condition = scopeCondition(moduleId);
  const parsed = parseStylesheet(css);
  return serializeStylesheet({ notices: parsed.notices, nodes: scopeNodes(parsed.nodes, condition) });
}

/**
 * Scopes a list of statements.
 *
 * @param nodes - the statements
 * @param condition - the scope condition
 * @returns the scoped statements
 */
function scopeNodes(nodes: readonly CssNode[], condition: string): CssNode[] {
  return nodes.map((node) => {
    if (node.kind === "rule") {
      const selector = splitTopLevel(node.selector, ",").map((part) => scopeSelector(part, condition)).join(",");
      return { kind: "rule", selector, children: scopeNodes(node.children, condition) };
    }
    if (node.kind === "at" && node.children !== undefined) {
      return { ...node, children: scopeNodes(node.children, condition) };
    }
    return node;
  });
}

/**
 * Appends the scope condition to the last compound of a complex selector, before a trailing pseudo-element.
 *
 * @example
 * ```ts
 * scopeSelector(".a > .b::placeholder", ":where(.s,.s *)"); // ".a > .b:where(.s,.s *)::placeholder"
 * ```
 *
 * @param selector - one complex selector
 * @param condition - the scope condition
 * @returns the scoped selector
 */
export function scopeSelector(selector: string, condition: string): string {
  const text = selector.trim();
  let compoundStart = 0;
  let pseudoElement = -1;
  for (let index = 0; index < text.length; index++) {
    const char = text[index] ?? "";
    if (char === "\\") {
      index++;
    } else if (char === "\"" || char === "'") {
      index = skipString(text, index);
    } else if (char === "(" || char === "[") {
      index = skipGroup(text, index);
    } else if (/[\s>+~]/.test(char)) {
      compoundStart = index + 1;
      pseudoElement = -1;
    } else if (char === ":" && pseudoElement === -1 && index >= compoundStart
      && (text[index + 1] === ":" || LEGACY_PSEUDO_ELEMENTS.test(text.slice(index)))) {
      pseudoElement = index;
      if (text[index + 1] === ":") {
        index++;
      }
    }
  }
  const at = pseudoElement === -1 ? text.length : pseudoElement;
  return `${text.slice(0, at)}${condition}${text.slice(at)}`;
}

/**
 * Lists the selectors of a stylesheet that do not carry the module's scope condition.
 *
 * @remarks
 * The build checks its finished stylesheets with it, after minification, so a stylesheet that reached the bundle
 * without passing the scoping rewrite, such as one a plugin emits, fails the build. A selector counts as
 * scoped when its text contains the condition, ignoring blanks.
 *
 * @param css - the stylesheet's text
 * @param moduleId - the module id
 * @returns the unscoped selectors, in order
 * @throws Error if the braces do not balance or `moduleId` is not a module id
 */
export function unscopedSelectors(css: string, moduleId: string): string[] {
  const condition = scopeCondition(moduleId);
  const found: string[] = [];
  const visit = (nodes: readonly CssNode[]): void => {
    for (const node of nodes) {
      if (node.kind === "rule") {
        for (const selector of splitTopLevel(node.selector, ",")) {
          if (!isScopedBy(selector, condition)) {
            found.push(selector);
          }
        }
        visit(node.children);
      } else if (node.kind === "at" && node.children !== undefined) {
        visit(node.children);
      }
    }
  };
  visit(parseStylesheet(css).nodes);
  return found;
}

/**
 * Tells whether a complex selector carries a scope condition in its last compound, as {@link scopeSelector} puts
 * it there, ignoring blanks.
 *
 * @example
 * ```ts
 * isScopedBy(".a .b:where(.s,.s *)", ":where(.s,.s *)");   // true
 * isScopedBy(":root:has(.b:where(.s,.s *))", ":where(.s,.s *)"); // false: only inside :has()
 * ```
 *
 * @param selector - one complex selector
 * @param condition - the scope condition
 * @returns `true` if the selector's subject is restricted by the condition
 */
export function isScopedBy(selector: string, condition: string): boolean {
  return carriesCondition(splitComplex(selector.trim()).compounds.at(-1) ?? "", condition.replace(/\s+/g, ""));
}

/**
 * Tells whether a compound carries the scope condition itself, not inside another pseudo-class's argument.
 *
 * @param compound - the compound selector
 * @param condition - the scope condition without blanks
 * @returns `true` if the condition stands at the compound's top level
 */
function carriesCondition(compound: string, condition: string): boolean {
  const text = compound.replace(/\s+/g, "");
  for (let index = 0; index < text.length; index++) {
    if (text.startsWith(condition, index)) {
      return true;
    }
    const char = text[index];
    if (char === "\\") {
      index++;
    } else if (char === "\"" || char === "'") {
      index = skipString(text, index);
    } else if (char === "(" || char === "[") {
      index = skipGroup(text, index);
    }
  }
  return false;
}
