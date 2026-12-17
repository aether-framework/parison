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

// @vitest-environment happy-dom

/**
 * The "good" fixture's own component test, run by Vitest with the fixture's `vite.config.ts`, as a module author runs
 * theirs: the preset must leave React, the SDK's test kit and the hook libraries to Vitest.
 *
 * @packageDocumentation
 */

import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";

import * as testing from "@parison/module-sdk/testing";

import { NoteEditor } from "./NoteEditor.tsx";

test("renders the view with the module's own React", () => {
  expect(typeof testing).toBe("object");
  render(<NoteEditor />);
  expect(screen.getByText("portal")).toBeTruthy();
});
