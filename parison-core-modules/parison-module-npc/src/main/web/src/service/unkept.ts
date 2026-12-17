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
 * Says that the browser could not keep a change that is not on the server yet.
 *
 * @packageDocumentation
 */

import { useToast } from "@parison/module-sdk";
import { useEffect } from "react";

/**
 * Tells the person, wherever they are, that closing the page now would lose a change: once when it begins, and again
 * only after everything was safe in between.
 *
 * @param atRisk - whether a change is in this page alone
 * @param message - what to say, already translated
 * @param first - asked before it is said; answers `false` when someone else on the page said it already
 */
export function useUnkeptToast(atRisk: boolean, message: string, first: () => boolean = () => true): void {
  const toast = useToast();
  useEffect(() => {
    if (atRisk && first()) toast({ kind: "error", message });
    // The words follow the language, which is no reason to say them again.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [atRisk]);
}
