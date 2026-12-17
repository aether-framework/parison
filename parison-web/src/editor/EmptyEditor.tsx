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
 * The editor with no document in front.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import { useEditorProject } from "@/editor/Editor";
import { StartView } from "@/editor/start/StartView";

/**
 * The editor with no document in front: the start page of the project on screen, which answers what needs the
 * person now.
 *
 * @returns the screen
 */
export function EmptyEditor(): ReactElement {
  const project = useEditorProject();
  return <StartView project={project} />;
}
