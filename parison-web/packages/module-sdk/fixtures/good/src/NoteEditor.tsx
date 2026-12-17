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
 * The lazily loaded view of the "good" fixture.
 *
 * @packageDocumentation
 */

import { useCallbackRef } from "@radix-ui/react-use-callback-ref";
import { useCounter } from "cjs-hooks";
import { Check } from "lucide-react";
import { useState } from "react";
import { createPortal } from "react-dom";

import { Button } from "@parison/ui";

/**
 * Edits a note: state, a callback from a library that uses hooks, a CommonJS hook library that requires React, an icon
 * and a portal into the document body.
 *
 * @returns the view
 */
export function NoteEditor() {
  const [count, setCount] = useState(0);
  const increment = useCallbackRef(() => setCount(count + 1));
  const [clicks, click] = useCounter();
  return (
    <div className="good-note flex gap-2 p-2 md:hidden">
      <Button onClick={increment}>
        <Check aria-hidden="true" /> {count}
      </Button>
      <Button onClick={click}>{clicks}</Button>
      {createPortal(<span className="good-portal shadow-md">portal</span>, document.body)}
    </div>
  );
}
