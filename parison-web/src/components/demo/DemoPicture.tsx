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
 * A card's live demo where one can run, and its illustration everywhere else: finding the demo an activity or a
 * release entry names, and loading the player only when one shows.
 *
 * @packageDocumentation
 */

import { useSlot, type DemoContribution } from "@parison/module-sdk";
import { lazy, Suspense, useMemo, useState, type ReactElement, type ReactNode } from "react";

import type { DemoSource } from "@/components/demo/LiveDemo";
import { SHELL_DEMOS } from "@/components/demo/shellDemos";
import { shellContributions } from "@/modules/bridge/host";

/** The shell's slot of live demos. */
export const DEMO_SLOT = "shell/demo@1";

/** The owner of Parison's own demos, as its release notes name it. */
const SHELL_OWNER = "shell";

/** The demos that failed on this page, by key: they show their illustration until the page loads again. */
const failedDemos = new Set<string>();

/** The player, loaded with the first demo that shows; the demo host comes with it. */
const LazyLiveDemo = lazy(async () => ({ default: (await import("@/components/demo/LiveDemo")).LiveDemo }));

/**
 * Finds the live demo an owner names.
 *
 * @param owner - the owner, a module id or `shell`; `null` or `undefined` for none
 * @param name - the demo's name, or `undefined` when the card names none
 * @returns the demo, or `null` when it cannot run here
 */
export type DemoResolver = (owner: string | null | undefined, name: string | undefined) => DemoSource | null;

/**
 * Returns the function that finds the live demos that can run here, for a page with many cards.
 *
 * @remarks
 * Parison's own demos (owner `shell`) are always there. A module's demo is its contribution to `shell/demo@1` with
 * that id, and can run only while the module is enabled in the open project and its UI has loaded; otherwise there is
 * none, and the card shows its illustration. No module is named here: the owner is data. The function keeps the same
 * source object for a demo while the slot's contributions stay the same.
 *
 * @returns the resolver
 */
export function useDemoResolver(): DemoResolver {
  const contributions = useSlot(DEMO_SLOT);
  return useMemo(() => {
    const sources = new Map<string, DemoSource>();
    for (const [name, demo] of Object.entries(SHELL_DEMOS)) {
      sources.set(`${SHELL_OWNER}:${name}`, { key: `${SHELL_OWNER}:${name}`, demo, module: null });
    }
    for (const contribution of contributions) {
      const definition = shellContributions().definition(contribution.module.id);
      if (definition !== null) {
        sources.set(contribution.key, { key: contribution.key, demo: contribution.value as DemoContribution, module: definition });
      }
    }
    return (owner, name) => (owner === null || owner === undefined || name === undefined ? null : (sources.get(`${owner}:${name}`) ?? null));
  }, [contributions]);
}

/**
 * Finds the live demo an owner names, when it can run here; {@link useDemoResolver} for one card.
 *
 * @param owner - the owner, a module id or `shell`; `null` or `undefined` for none
 * @param name - the demo's name, or `undefined` when the card names none
 * @returns the demo, or `null`
 */
export function useDemoSource(owner: string | null | undefined, name: string | undefined): DemoSource | null {
  return useDemoResolver()(owner, name);
}

/**
 * Shows a card's live demo, or what stands for it where it cannot run.
 *
 * @remarks
 * Without a demo, after the demo failed once on this page, or while the player loads, `fallback` shows: the card's
 * illustration or scene, so a card always has its picture.
 *
 * @example
 * ```tsx
 * const source = useDemoSource(item.owner, item.entry.demo);
 * <DemoPicture source={source} playing={playing === key} fallback={<Illustration … />} />
 * ```
 *
 * @param props - the demo, whether it plays, and what stands for it
 * @returns the demo or the fallback
 */
export function DemoPicture({ source, playing, fallback }: { readonly source: DemoSource | null; readonly playing: boolean; readonly fallback: ReactNode }): ReactElement {
  const [, setFailures] = useState(0);
  if (source === null || failedDemos.has(source.key)) {
    return <>{fallback}</>;
  }
  return (
    <Suspense fallback={fallback}>
      <LazyLiveDemo
        source={source}
        playing={playing}
        fallback={fallback}
        onFailure={() => {
          failedDemos.add(source.key);
          setFailures((count) => count + 1);
        }}
      />
    </Suspense>
  );
}

/**
 * Forgets which demos failed, as a new page does; for tests.
 */
export function forgetDemoFailures(): void {
  failedDemos.clear();
}
