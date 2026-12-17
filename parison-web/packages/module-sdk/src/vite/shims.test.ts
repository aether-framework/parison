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
 * Tests of the development shims, the Tailwind rewrite and the identity probe source.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { probeSource, shimSource, shimSpecifier, shimUrl } from "./shims.ts";
import { SHARED_SPECIFIERS } from "./specifiers.ts";
import { rewriteTailwindImport, utilitiesOnlyImport } from "./tailwind.ts";

describe("shimUrl", () => {
  test("puts the shim under the server's origin", () => {
    assert.equal(shimUrl("http://localhost:5174", "react"), "http://localhost:5174/@parison-shim/react.js");
    assert.equal(shimUrl("http://localhost:5174", "@parison/ui"), "http://localhost:5174/@parison-shim/parison-ui.js");
  });
});

describe("shimSource", () => {
  test("re-exports the bare specifier, with the default export only for React and React DOM", () => {
    assert.equal(shimSource("react"), "export * from \"react\";\nexport { default } from \"react\";\n");
    assert.equal(shimSource("react-dom"), "export * from \"react-dom\";\nexport { default } from \"react-dom\";\n");
    assert.equal(shimSource("react/jsx-runtime"), "export * from \"react/jsx-runtime\";\n");
    assert.equal(shimSource("@parison/module-sdk"), "export * from \"@parison/module-sdk\";\n");
  });
});

describe("shimSpecifier", () => {
  test("maps every shim path back to its specifier", () => {
    for (const specifier of SHARED_SPECIFIERS) {
      const path = new URL(shimUrl("http://localhost:5174", specifier)).pathname;
      assert.equal(shimSpecifier(path), specifier, path);
    }
  });

  test("rejects other paths", () => {
    for (const path of ["/@parison-shim/react", "/@parison-shim/lucide-react.js", "/@parison-shared/react.js",
      "/src/index.ts", "/@parison-shim/.js", ""]) {
      assert.equal(shimSpecifier(path), undefined, path);
    }
  });
});

describe("probeSource", () => {
  test("exports the React functions and the build-time fields under the given name", () => {
    assert.equal(probeSource("__parisonProbe", { sdk: "0.1.0", contracts: { documentView: 1 } }), [
      "",
      "import { useState as __parisonProbeUseState } from \"react\";",
      "import { jsx as __parisonProbeJsx } from \"react/jsx-runtime\";",
      "export const __parisonProbe = Object.freeze({ useState: __parisonProbeUseState, jsx: __parisonProbeJsx, "
        + "sdk: \"0.1.0\", contracts: Object.freeze({\"documentView\":1}) });",
      "",
    ].join("\n"));
  });
});

describe("rewriteTailwindImport", () => {
  test("replaces the plain import with the utilities-only statements", () => {
    assert.equal(rewriteTailwindImport("@import \"tailwindcss\";\n.notes-a { padding: 0; }", false),
      "@layer theme, base, components, utilities;\n"
      + "@import \"tailwindcss/theme.css\" layer(theme) theme(reference);\n"
      + "@import \"tailwindcss/utilities.css\" layer(utilities) source(none);\n"
      + "@source \"./\";\n"
      + ".notes-a { padding: 0; }");
  });

  test("adds the kit's preset when the kit is installed", () => {
    assert.equal(utilitiesOnlyImport(true), "@layer theme, base, components, utilities;\n"
      + "@import \"tailwindcss/theme.css\" layer(theme) theme(reference);\n"
      + "@import \"tailwindcss/utilities.css\" layer(utilities) source(none);\n"
      + "@import \"@parison/ui/preset.css\";\n"
      + "@source \"./\";");
  });

  test("scans the given source directory", () => {
    assert.equal(rewriteTailwindImport("@import \"tailwindcss\";", false, "../src"),
      "@layer theme, base, components, utilities;\n"
      + "@import \"tailwindcss/theme.css\" layer(theme) theme(reference);\n"
      + "@import \"tailwindcss/utilities.css\" layer(utilities) source(none);\n"
      + "@source \"../src\";");
  });

  test("accepts single quotes and spacing", () => {
    assert.equal(rewriteTailwindImport("@import   'tailwindcss' ;", false), utilitiesOnlyImport(false));
  });

  test("leaves other stylesheets alone", () => {
    for (const css of [".a{}", "@import \"tailwindcss/utilities.css\" layer(utilities);",
      "@import \"tailwindcss\" source(none);", "@import \"tailwindcss-animate\";"]) {
      assert.equal(rewriteTailwindImport(css, true), undefined, css);
    }
  });

  test("gives the same answer on repeated calls", () => {
    assert.notEqual(rewriteTailwindImport("@import \"tailwindcss\";", false), undefined);
    assert.notEqual(rewriteTailwindImport("@import \"tailwindcss\";", false), undefined);
  });
});
