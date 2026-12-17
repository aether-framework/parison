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
 * Tests of the stylesheet guard.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { checkStylesheet, isScopedSelector, moduleNamePrefix } from "./cssGuard.ts";
import { scopeStylesheet } from "./cssScope.ts";

/** The module the stylesheets of these tests belong to. */
const MODULE = "acme.notes";

/** A stylesheet as Tailwind 4.3.5 compiles it for utilities only, abridged from a real build. */
const TAILWIND_OUTPUT = "/*! tailwindcss v4.3.5 | MIT License | https://tailwindcss.com */\n"
  + "@layer properties{@supports (((-webkit-hyphens:none)) and (not (margin-trim:block))) or ((-moz-orient:inline) and "
  + "(not (color:rgb(from red r g b)))){*,:before,:after,::backdrop{--tw-translate-x:0;--tw-border-style:solid;"
  + "--tw-shadow:0 0 #0000}}}@layer theme,base,components;@layer utilities{.translate-x-1{--tw-translate-x:var("
  + "--spacing,.25rem);translate:var(--tw-translate-x) var(--tw-translate-y)}.animate-spin{animation:var("
  + "--animate-spin,spin 1s linear infinite)}@media (width>=48rem){.md\\:hidden{display:none}}}"
  + "@property --tw-translate-x{syntax:\"*\";inherits:false;initial-value:0}@keyframes spin{to{transform:rotate(360deg)}}"
  + "/*$vite$:1*/";

/** Tailwind 4.3.5's selectors for the variants and utilities whose subject is not the class itself. */
const TAILWIND_SELECTORS = ":where(.space-x-2>:not(:last-child)){margin:0}:is(.\\*\\:p-2>*){padding:0}"
  + ".group:hover .group-hover\\:x{a:b}.peer:checked~.peer-checked\\:x{a:b}.divide-y>:not(:last-child){a:b}"
  + ".placeholder\\:x::placeholder{a:b}.\\[\\&_td\\]\\:p-0 td{a:b}.has-\\[\\:checked\\]\\:x:has(:checked){a:b}"
  + ".dark\\:x:where(.dark,.dark *){a:b}.not-hover\\:x:not(:hover){a:b}";

/**
 * Checks a stylesheet of the test module.
 *
 * @param css - the stylesheet
 * @returns the problems
 */
function check(css: string): string[] {
  return checkStylesheet(css, MODULE);
}

describe("checkStylesheet", () => {
  test("accepts Tailwind's utilities with @layer properties, @property and @keyframes", () => {
    assert.deepEqual(check(TAILWIND_OUTPUT), []);
  });

  test("accepts Tailwind's variants and utilities whose subject lies inside a class", () => {
    assert.deepEqual(check(TAILWIND_SELECTORS), []);
  });

  test("accepts rules with a class or an id, also nested in conditional rules and layers", () => {
    const css = ".translation-grid td{padding:0}#translation-root>*{margin:0}"
      + "@media (min-width:40rem){.translation-cell:hover{color:red}}"
      + "@supports (display:grid){@layer components{.translation-grid{display:grid}}}"
      + "@container (width>10rem){.a .b{gap:0}}@starting-style{.translation-cell{opacity:0}}";
    assert.deepEqual(check(css), []);
  });

  test("accepts the prefixed global definitions and the statements", () => {
    const css = "@charset \"utf-8\";@layer theme,base,components,utilities;"
      + "@font-face{font-family:\"pm-acme--notes-serif\";src:url(notes.woff2)}"
      + "@counter-style pm-acme--notes-stars{system:cyclic;symbols:\"*\"}"
      + "@font-feature-values pm-acme--notes-serif{@swash{fancy:1}}"
      + "@font-palette-values --pm-acme--notes-warm{font-family:pm-acme--notes-serif}"
      + "@-webkit-keyframes pm-acme--notes-pulse{from{opacity:0}}@keyframes \"pm-acme--notes-fade\"{to{opacity:0}}"
      + "@property --pm-acme--notes-angle{syntax:\"<angle>\";inherits:false;initial-value:0deg}";
    assert.deepEqual(check(css), []);
  });

  test("accepts Tailwind's own keyframes, which the shell defines identically", () => {
    assert.deepEqual(check("@keyframes spin{}@keyframes ping{}@keyframes pulse{}@keyframes bounce{}"), []);
  });

  test("rejects global names without the module's prefix", () => {
    assert.deepEqual(check("@keyframes fade{}@font-face{font-family:Inter;src:url(a)}@font-face{src:url(b)}"
      + "@counter-style stars{}@font-feature-values Inter, pm-acme--notes-a{}@font-palette-values --warm{}"
      + "@property --primary{syntax:\"<color>\"}@keyframes pm-acme--other{}"), [
      "@keyframes \"fade\" must start with \"pm-acme--notes-\", so it cannot replace one of the shell's",
      "the @font-face family \"Inter\" must start with \"pm-acme--notes-\", so it cannot replace one of the shell's",
      "the @font-face family \"\" must start with \"pm-acme--notes-\", so it cannot replace one of the shell's",
      "@counter-style \"stars\" must start with \"pm-acme--notes-\", so it cannot replace one of the shell's",
      "the @font-feature-values family \"Inter\" must start with \"pm-acme--notes-\", so it cannot replace one of the "
        + "shell's",
      "@font-palette-values \"--warm\" must start with \"--pm-acme--notes-\", so it cannot replace one of the shell's",
      "@property \"--primary\" must start with \"--pm-acme--notes-\", so it cannot replace one of the shell's",
      "@keyframes \"pm-acme--other\" must start with \"pm-acme--notes-\", so it cannot replace one of the shell's",
    ]);
  });

  test("reports everything inside the utilities layer like anywhere else", () => {
    assert.deepEqual(check("@layer utilities{body{margin:0}*{color:red}:root{--primary:red}.ok{color:red}}"), [
      "the rule for \"body\" selects elements outside the module",
      "the rule for \"*\" selects elements outside the module",
      "the rule for \":root\" selects elements outside the module",
    ]);
  });

  test("rejects rules for the root, html, body, the shell's root, the universal selector and bare elements", () => {
    assert.deepEqual(check(":root{--primary:red}html{color:red}body{margin:0}#root{display:none}*{box-sizing:border-box}"
      + "button{padding:0}"), [
      "the rule for \":root\" selects elements outside the module",
      "the rule for \"html\" selects elements outside the module",
      "the rule for \"body\" selects elements outside the module",
      "the rule for \"#root\" selects elements outside the module",
      "the rule for \"*\" selects elements outside the module",
      "the rule for \"button\" selects elements outside the module",
    ]);
  });

  test("rejects selectors that reach outside through :is, :where, :has or a sibling combinator", () => {
    assert.deepEqual(check(":is(.notes, body){margin:0}:where(html,.notes){color:red}body:has(.notes-open){overflow:"
      + "hidden}:has(>.notes){color:red}:root:has(.notes){color:red}.notes~*{display:none}.notes+p{color:red}"
      + ":nth-child(2 of .notes){color:red}"), [
      "the rule for \":is(.notes, body)\" selects elements outside the module",
      "the rule for \":where(html,.notes)\" selects elements outside the module",
      "the rule for \"body:has(.notes-open)\" selects elements outside the module",
      "the rule for \":has(>.notes)\" selects elements outside the module",
      "the rule for \":root:has(.notes)\" selects elements outside the module",
      "the rule for \".notes~*\" selects elements outside the module",
      "the rule for \".notes+p\" selects elements outside the module",
      "the rule for \":nth-child(2 of .notes)\" selects elements outside the module",
    ]);
  });

  test("checks nested rules against their parent", () => {
    assert.deepEqual(check(".notes{color:red;&:hover{color:blue}> .title{margin:0}p{margin:0}"
      + "@media (x){color:red;.c{gap:0}}:root &{color:red}}"), []);
    assert.deepEqual(check(".notes{ :root:has(&){color:red} & ~ *{color:red} }"), [
      "the rule for \":root:has(&)\" selects elements outside the module",
      "the rule for \"& ~ *\" selects elements outside the module",
    ]);
  });

  test("reports each global selector of a list and keeps the scoped ones", () => {
    assert.deepEqual(check(".notes-a, h1, .notes-b p, ::selection{color:red}"), [
      "the rule for \"h1\" selects elements outside the module",
      "the rule for \"::selection\" selects elements outside the module",
    ]);
  });

  test("rejects global rules inside conditional rules and other layers", () => {
    assert.deepEqual(check("@media print{body{margin:0}}@layer theme{:root{--x:1}}"
      + "@layer base{@supports (display:grid){ul{margin:0}}}"), [
      "the rule for \"body\" selects elements outside the module",
      "the rule for \":root\" selects elements outside the module",
      "the rule for \"ul\" selects elements outside the module",
    ]);
  });

  test("allows only Tailwind's rule in @layer properties, setting only --tw-* properties", () => {
    assert.deepEqual(check("@layer properties{@supports (x:y){*,:before,:after,::backdrop{--tw-a:0;color:red;"
      + "--brand:blue}}}@layer properties{@media print{*{--tw-a:0}}}@layer properties{*{--tw-ring-shadow:0}}"
      + "@layer properties{body{--tw-a:0}}"), [
      "@layer properties sets \"color\" for \"*,:before,:after,::backdrop\"; only --tw-* properties may be set there",
      "@layer properties sets \"--brand\" for \"*,:before,:after,::backdrop\"; only --tw-* properties may be set there",
      "@media is not allowed in @layer properties",
      "@layer properties has a rule for \"*\"; only Tailwind's rule for \"*, ::before, ::after, ::backdrop\" may stand "
        + "there",
      "@layer properties has a rule for \"body\"; only Tailwind's rule for \"*, ::before, ::after, ::backdrop\" may "
        + "stand there",
    ]);
  });

  test("accepts Tailwind's unminified properties rule", () => {
    assert.deepEqual(check("@layer properties {\n  @supports (x: y) {\n    *, ::before, ::after, ::backdrop {\n"
      + "      --tw-shadow: 0 0 #0000;\n    }\n  }\n}"), []);
  });

  test("treats @layer properties below the top level as an ordinary layer", () => {
    assert.deepEqual(check("@media (x){@layer properties{*{--tw-x:1}}}"), [
      "the rule for \"*\" selects elements outside the module",
    ]);
  });

  test("rejects @import, @namespace, @page and unknown at-rules", () => {
    assert.deepEqual(check("@import url(other.css);@namespace svg url(http://www.w3.org/2000/svg);"
      + "@page{margin:0}@view-transition{navigation:auto}"), [
      "@import is not allowed in a module stylesheet",
      "@namespace is not allowed in a module stylesheet",
      "@page is not allowed in a module stylesheet",
      "@view-transition is not allowed in a module stylesheet",
    ]);
  });

  test("accepts @scope with a class root and rejects @scope without one", () => {
    assert.deepEqual(check("@scope (.notes-card){:scope{color:red}img{width:100%}}"), []);
    assert.deepEqual(check("@scope (.notes-card) to (.notes-footer){img{width:100%}}"), []);
    assert.deepEqual(check("@scope (main){img{width:100%}}"), [
      "@scope (main) has a root outside the module; its root must be one of the module's elements",
    ]);
    assert.deepEqual(check("@scope {img{width:100%}}"), [
      "@scope  has a root outside the module; its root must be one of the module's elements",
    ]);
  });

  test("ignores braces and selectors inside comments and strings", () => {
    const css = "/* body { margin: 0 } */.notes-a::before{content:\"} body {\"}.notes-b[data-x=\"{\"]{color:red}";
    assert.deepEqual(check(css), []);
  });

  test("returns no problems for an empty stylesheet", () => {
    assert.deepEqual(check(""), []);
    assert.deepEqual(check("  /* nothing */  "), []);
  });

  test("throws on unbalanced braces", () => {
    assert.throws(() => check(".a{color:red"), /unclosed block/);
    assert.throws(() => check("@media print{.a{color:red}"), /unclosed block/);
    assert.throws(() => check(".a{color:red}}"), /unmatched closing brace/);
  });

  test("throws on an invalid module id", () => {
    assert.throws(() => checkStylesheet("", "notes"), /"notes" is not a module id/);
  });
});

describe("checkStylesheet of a scoped stylesheet", () => {
  test("accepts the scoping rewrite of Tailwind's output and of nested rules", () => {
    const css = scopeStylesheet(`${TAILWIND_OUTPUT}${TAILWIND_SELECTORS}.notes{&:hover{color:red}p{margin:0}}`, MODULE);
    assert.deepEqual(checkStylesheet(css, MODULE, { scoped: true }), []);
  });

  test("reports every selector without the scope condition, and unprefixed names", () => {
    assert.deepEqual(checkStylesheet("body{margin:0}.a:where(.pm-acme--notes,.pm-acme--notes *){b:c}"
      + ":root:has(.a:where(.pm-acme--notes,.pm-acme--notes *)){x:y}@keyframes fade{}", MODULE, { scoped: true }), [
      "the rule for \"body\" is not scoped to the module; it reached the bundle without passing the preset's "
        + "stylesheet rewrite, for example from a plugin that emits CSS",
      "the rule for \":root:has(.a:where(.pm-acme--notes,.pm-acme--notes *))\" is not scoped to the module; it reached "
        + "the bundle without passing the preset's stylesheet rewrite, for example from a plugin that emits CSS",
      "@keyframes \"fade\" must start with \"pm-acme--notes-\", so it cannot replace one of the shell's",
    ]);
  });
});

describe("moduleNamePrefix", () => {
  test("is the scope class followed by a hyphen", () => {
    assert.equal(moduleNamePrefix("core.translation"), "pm-core--translation-");
  });
});

describe("isScopedSelector", () => {
  test("counts classes and ids", () => {
    for (const selector of [".a", "#a", "div.a", "a#b:hover", ".md\\:hidden", ".\\31 0", ".-mt-2", "._x", ".é",
      ":where(.space-x-2>:not(:last-child))", ":is(.dark *)", ".a::after", "* + .x", ".a ~ .b", ".a > b ~ c",
      "body .x", ":is(.a, .b) p"]) {
      assert.equal(isScopedSelector(selector), true, selector);
    }
  });

  test("does not count negated classes, attribute values, escaped dots, numbers or the shell's root", () => {
    for (const selector of ["body:not(.a)", ":not(.a, .b) p", "[data-x=\".a\"]", "[class~=a]", "a\\.b", "li:nth-child(2n)",
      "*", ":root", "::selection", "html", "", "#root", "#root > div", "&", ":is(.a, body)", ".a ~ *", ".a + p"]) {
      assert.equal(isScopedSelector(selector), false, selector);
    }
  });

  test("counts a class after a closed negation", () => {
    assert.equal(isScopedSelector("p:not(.a) .b"), true);
  });

  test("reads a nested selector relative to its parent", () => {
    assert.equal(isScopedSelector("p", true), true);
    assert.equal(isScopedSelector("> p", true), true);
    assert.equal(isScopedSelector("&:hover", true), true);
    assert.equal(isScopedSelector("body &", true), true);
    assert.equal(isScopedSelector("~ p", true), false);
    assert.equal(isScopedSelector(":root:has(&)", true), false);
    assert.equal(isScopedSelector("p", false), false);
    assert.equal(isScopedSelector(":is(&, .a)", true), true);
  });
});
