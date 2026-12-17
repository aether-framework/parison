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
 * Runs a property over a fixed list of seeds and reports every kind of failure once, with its smallest case.
 *
 * @remarks
 * Test support, not part of the SDK's API. A property returns `null` when a case holds and a {@link Failure}
 * otherwise; the failure's label names what broke, so one run tells different defects apart rather than stopping at
 * the first. A property that throws fails with the label `threw`.
 *
 * @packageDocumentation
 */

import { Rng } from "../../document/chaos/rng.ts";

/**
 * Why a case does not hold.
 */
export interface Failure {
  /** What broke, the same text for every case that breaks the same way. */
  readonly label: string;
  /** The details of this case. */
  readonly detail: string;
}

/**
 * A check of one case.
 *
 * @typeParam C - the case
 */
export type Property<C> = (subject: C) => Failure | null;

/**
 * One kind of failure a run found.
 *
 * @typeParam C - the case
 */
export interface Finding<C> {
  /** What broke. */
  readonly label: string;
  /** The first seed that broke this way. */
  readonly seed: number;
  /** Every seed that broke this way. */
  readonly seeds: readonly number[];
  /** The first failing case, made as small as the shrinker could. */
  readonly minimal: C;
  /** The details of the smallest case. */
  readonly detail: string;
}

/**
 * What a run needs.
 *
 * @typeParam C - the case
 */
export interface Run<C> {
  /** The seeds, one case each. */
  readonly seeds: readonly number[];
  /** Makes the case of a seed. */
  readonly generate: (rng: Rng) => C;
  /** The check. */
  readonly property: Property<C>;
  /** Makes a failing case smaller while a check still fails; absent, cases are reported as generated. */
  readonly shrink?: (subject: C, fails: (candidate: C) => boolean) => C;
}

/**
 * Checks a case and turns a thrown error into a failure.
 *
 * @typeParam C - the case
 * @param property - the check
 * @param subject - the case
 * @returns the failure, or `null`
 */
export function attempt<C>(property: Property<C>, subject: C): Failure | null {
  try {
    return property(subject);
  } catch (error: unknown) {
    const message = error instanceof Error ? `${error.name}: ${error.message}` : String(error);
    return { label: "threw", detail: message };
  }
}

/**
 * Runs a property over every seed.
 *
 * @typeParam C - the case
 * @param run - the seeds, the generator, the check and the shrinker
 * @returns one finding per kind of failure, in the order they were met; empty when every case holds
 */
export function check<C>(run: Run<C>): Finding<C>[] {
  const byLabel = new Map<string, { seeds: number[]; subject: C }>();
  for (const seed of run.seeds) {
    const subject = run.generate(new Rng(seed));
    const failure = attempt(run.property, subject);
    if (failure !== null) {
      const known = byLabel.get(failure.label);
      if (known === undefined) {
        byLabel.set(failure.label, { seeds: [seed], subject });
      } else {
        known.seeds.push(seed);
      }
    }
  }
  const findings: Finding<C>[] = [];
  for (const [label, { seeds, subject }] of byLabel) {
    const minimal = run.shrink === undefined ? subject : run.shrink(subject, (candidate) => attempt(run.property, candidate)?.label === label);
    const failure = attempt(run.property, minimal);
    findings.push({ label, seed: seeds[0] as number, seeds, minimal, detail: failure === null ? "" : failure.detail });
  }
  return findings;
}

/**
 * Writes the findings of a run as the message of a failed test: per kind of failure the seeds, the details and the
 * smallest case.
 *
 * @typeParam C - the case
 * @param findings - the findings
 * @param total - how many seeds ran
 * @param show - writes a case
 * @returns the message
 */
export function report<C>(findings: readonly Finding<C>[], total: number, show: (subject: C) => string): string {
  return findings
    .map((finding) => {
      const listed = finding.seeds.slice(0, 8).join(", ");
      const more = finding.seeds.length > 8 ? ", ..." : "";
      return `${finding.label}\n  ${String(finding.seeds.length)} of ${String(total)} seeds fail (seed ${listed}${more}); smallest case of seed ${String(finding.seed)}:\n${show(finding.minimal)}\n  ${finding.detail}`;
    })
    .join("\n\n");
}

/**
 * Returns a fixed list of consecutive seeds.
 *
 * @param count - how many seeds
 * @param first - the first seed
 * @returns the seeds `first`, `first + 1`, and so on
 */
export function seedList(count: number, first = 1): readonly number[] {
  return Array.from({ length: count }, (_unused, index) => first + index);
}
