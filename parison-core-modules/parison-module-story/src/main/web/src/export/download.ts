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
 * Hands a written file to the person.
 *
 * @packageDocumentation
 */

import type { WrittenFile } from "./requests.ts";

/**
 * How long the address of a file stays valid after its download began, in milliseconds; some browsers read the file
 * only after the click returned.
 */
export const REVOKE_MS = 60_000;

/**
 * Saves a file in the person's downloads, byte for byte as the server wrote it.
 *
 * @param file - the file
 */
export function download(file: WrittenFile): void {
  const address = URL.createObjectURL(new Blob([file.text], { type: "text/markdown;charset=utf-8" }));
  const link = document.createElement("a");
  link.href = address;
  link.download = file.name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(address), REVOKE_MS);
}
