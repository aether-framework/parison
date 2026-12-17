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
 * Tests of the scope class and the scoping rewrite.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { moduleScopeClass } from "../contracts/bundle.ts";
import { isScopedBy, scopeCondition, scopeSelector, scopeStylesheet, unscopedSelectors } from "./cssScope.ts";

/** The scope condition of the test module. */
const S = ":where(.pm-acme--notes,.pm-acme--notes *)";

/**
 * Scopes a stylesheet of the test module.
 *
 * @param css - the stylesheet
 * @returns the scoped stylesheet
 */
function scope(css: string): string {
  return scopeStylesheet(css, "acme.notes");
}

describe("moduleScopeClass", () => {
  test("is pm- and the module id with every dot written as two hyphens", () => {
    assert.equal(moduleScopeClass("core.translation"), "pm-core--translation");
    assert.equal(moduleScopeClass("acme.tile-maps.extra"), "pm-acme--tile-maps--extra");
  });

  test("is the same for the same id and different for ids that a single hyphen would merge", () => {
    assert.equal(moduleScopeClass("a.b-c"), moduleScopeClass("a.b-c"));
    assert.notEqual(moduleScopeClass("a.b-c"), moduleScopeClass("a-b.c"));
  });

  test("is a valid CSS class name", () => {
    for (const id of ["core.translation", "a1.b2-c3", "z.y.x"]) {
      assert.match(moduleScopeClass(id), /^-?[_a-zA-Z][_a-zA-Z0-9-]*$/, id);
    }
  });

  test("refuses an invalid module id", () => {
    for (const id of ["translation", "Core.translation", "", "core..translation", "core.translation."]) {
      assert.throws(() => moduleScopeClass(id), /is not a module id/, id);
    }
  });
});

describe("scopeCondition", () => {
  test("matches the scope element and its descendants", () => {
    assert.equal(scopeCondition("acme.notes"), S);
  });
});

describe("scopeSelector", () => {
  test("appends the condition to the last compound", () => {
    assert.equal(scopeSelector(".a", S), `.a${S}`);
    assert.equal(scopeSelector(".a > .b", S), `.a > .b${S}`);
    assert.equal(scopeSelector(".peer:checked~.x", S), `.peer:checked~.x${S}`);
    assert.equal(scopeSelector("*", S), `*${S}`);
    assert.equal(scopeSelector("&:hover", S), `&:hover${S}`);
    assert.equal(scopeSelector("> p", S), `> p${S}`);
  });

  test("puts the condition before a trailing pseudo-element", () => {
    assert.equal(scopeSelector(".a::before", S), `.a${S}::before`);
    assert.equal(scopeSelector(".a:after", S), `.a${S}:after`);
    assert.equal(scopeSelector(".x::placeholder", S), `.x${S}::placeholder`);
    assert.equal(scopeSelector("::backdrop", S), `${S}::backdrop`);
    assert.equal(scopeSelector(".a::-webkit-scrollbar:horizontal", S), `.a${S}::-webkit-scrollbar:horizontal`);
    assert.equal(scopeSelector(".a:first-letter", S), `.a${S}:first-letter`);
  });

  test("does not mistake pseudo-classes, escapes or arguments for pseudo-elements or combinators", () => {
    assert.equal(scopeSelector(".md\\:hidden", S), `.md\\:hidden${S}`);
    assert.equal(scopeSelector(".a:hover", S), `.a:hover${S}`);
    assert.equal(scopeSelector(".a:before-x", S), `.a:before-x${S}`);
    assert.equal(scopeSelector(":is(.a > .b, .c::before)", S), `:is(.a > .b, .c::before)${S}`);
    assert.equal(scopeSelector("li:nth-child(2n + 1)", S), `li:nth-child(2n + 1)${S}`);
    assert.equal(scopeSelector("[data-x=\"a b\"]", S), `[data-x="a b"]${S}`);
  });
});

describe("scopeStylesheet", () => {
  test("scopes every selector of every rule, nested and inside at-rules", () => {
    assert.equal(scope(".hidden,.a .b{display:none}@media (width>=48rem){.md\\:flex{display:flex}}"
      + ".n{color:red;&:hover{color:blue}p{margin:0}}@layer properties{@supports (x:y){*,:before{--tw-a:0}}}"),
    `.hidden${S},.a .b${S}{display:none;}@media (width>=48rem){.md\\:flex${S}{display:flex;}}`
      + `.n${S}{color:red;&:hover${S}{color:blue;}p${S}{margin:0;}}`
      + `@layer properties{@supports (x:y){*${S},${S}:before{--tw-a:0;}}}`);
  });

  test("keeps blocks without selectors and statements as they are", () => {
    assert.equal(scope("@charset \"utf-8\";@layer theme,base;@keyframes pm-acme--notes-fade{from{opacity:0}to{opacity:1}}"
      + "@font-face{font-family:pm-acme--notes-serif;src:url(a.woff2)}@property --tw-x{syntax:\"*\";inherits:false}"),
    "@charset \"utf-8\";@layer theme,base;@keyframes pm-acme--notes-fade{from{opacity:0}to{opacity:1}}"
      + "@font-face{font-family:pm-acme--notes-serif;src:url(a.woff2)}@property --tw-x{syntax:\"*\";inherits:false}");
  });

  test("keeps license notices at the top and drops other comments", () => {
    assert.equal(scope("/*! tailwindcss */.a{/* x */color:red}/* y */"), `/*! tailwindcss */.a${S}{color:red;}`);
  });

  test("keeps a custom property whose value holds braces", () => {
    assert.equal(scope(".a{--x:{b:c};color:red}"), `.a${S}{--x:{b:c};color:red;}`);
  });

  test("produces a stylesheet without unscoped selectors", () => {
    assert.deepEqual(unscopedSelectors(scope(".a{&~*{x:y}}::selection{x:y}@scope (.r){:scope{x:y}}"), "acme.notes"), []);
  });
});

describe("unscopedSelectors and isScopedBy", () => {
  test("find selectors whose last compound lacks the condition", () => {
    assert.deepEqual(unscopedSelectors(`.a${S},body{x:y}:root:has(.a${S}){x:y}.a${S} .b{x:y}`, "acme.notes"),
      ["body", `:root:has(.a${S})`, `.a${S} .b`]);
  });

  test("ignore blanks inside the condition", () => {
    assert.equal(isScopedBy(".a:where(.pm-acme--notes, .pm-acme--notes *)", S), true);
    assert.equal(isScopedBy(".a", S), false);
  });
});
