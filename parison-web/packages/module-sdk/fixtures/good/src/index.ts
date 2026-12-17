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
 * The entry of the "good" fixture: a module UI with one document view, loaded lazily.
 *
 * @packageDocumentation
 */

import { defineModule, documentType } from "@parison/module-sdk";

import "./module.css";

/** The fixture's document type. */
const NOTE = documentType<{ readonly text: string }>("fixture.good", "note");

export default defineModule({
  id: "fixture.good",
  views: [{ id: "note-editor", documentType: NOTE, load: async () => (await import("./NoteEditor.tsx")).NoteEditor }],
});
