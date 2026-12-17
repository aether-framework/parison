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
 * The one way to add a project from anywhere in the frame: the guided page that creates one from its name, from what
 * the game holds, or from an archive another Parison server exported.
 *
 * @packageDocumentation
 */

import { Slot } from "radix-ui";
import type { ReactElement, ReactNode } from "react";
import { useNavigate } from "react-router";

/**
 * Makes its child open the guided page that creates a project.
 *
 * @remarks
 * The child keeps its own look and words; clicking it opens `/new-project`, where "Just create it" stays one click
 * away for people who only want a name.
 *
 * @example
 * ```tsx
 * <NewProject><Button>Create project</Button></NewProject>
 * ```
 *
 * @param props - the element that opens it
 * @returns the element
 */
export function NewProject({ children }: { readonly children: ReactNode }): ReactElement {
  const navigate = useNavigate();
  return <Slot.Root onClick={() => void navigate("/new-project")}>{children}</Slot.Root>;
}
