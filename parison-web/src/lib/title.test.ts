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
 * Tests of the browser tab's title: the most specific part first, the product last, empty parts left out.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { pageTitle, PRODUCT_TITLE } from "./title.ts";

describe("pageTitle", () => {
  it("names what is in front, then where, then the product", () => {
    assert.equal(pageTitle(["Dialogue Sonnenbach", "Starely"]), "Dialogue Sonnenbach · Starely · Parison");
  });

  it("leaves out parts that are not known yet, and is the product's name alone without any", () => {
    assert.equal(pageTitle([undefined, "Starely", null, "  "]), "Starely · Parison");
    assert.equal(pageTitle([]), PRODUCT_TITLE);
  });
});
