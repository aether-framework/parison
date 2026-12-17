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
 * What the server settings say about which AI clients reach the server, as facts about the public address an
 * administrator set: hosted clients such as claude.ai and ChatGPT connect from their makers' servers on the internet
 * and need a public HTTPS address. The address a browser or a service happens to use (a `localhost` behind a reverse
 * proxy, a private network address) says nothing about what the internet reaches, so it is never judged.
 *
 * @packageDocumentation
 */

/**
 * What the public address is.
 *
 * - `none`: no public address is set.
 * - `http`: the public address is not HTTPS; hosted clients refuse it.
 * - `https`: the public address is HTTPS.
 */
export type PublicAddress = "none" | "http" | "https";

/** What the server settings say about the public address. */
export interface Reachability {
  /** What the public address is. */
  readonly kind: PublicAddress;
  /** The public address as set, trimmed; empty when none is set. */
  readonly address: string;
}

/**
 * Tells what the public address an administrator set is.
 *
 * @param publicUrl - the public address, or nothing
 * @returns whether one is set and whether it is HTTPS, with the address
 */
export function reachabilityOf(publicUrl: string | null | undefined): Reachability {
  const address = publicUrl?.trim() ?? "";
  if (address === "") {
    return { kind: "none", address };
  }
  return { kind: address.toLowerCase().startsWith("https://") ? "https" : "http", address };
}
