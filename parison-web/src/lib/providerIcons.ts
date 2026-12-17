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
 * The icons of sign-in buttons: the names an administrator chooses from, and the drawn icon of each.
 *
 * @remarks
 * A provider's button never shows the provider's own logo. Its icon is a plain symbol of what it stands for: a key for
 * a studio's own sign-in, a building for a company directory, a game pad for a community. A name this shell does not
 * know, which an administrator may have set through the API, shows the generic sign-in icon.
 *
 * @packageDocumentation
 */

import { Building2, Gamepad2, Globe, KeyRound, LogIn, Shield, UsersRound, type LucideIcon } from "lucide-react";

/** The icon names an administrator can choose for a sign-in button, in the order they are offered. */
export const PROVIDER_ICON_NAMES = ["key", "building", "gamepad", "shield", "users", "globe"] as const;

/** An icon name an administrator can choose. */
export type ProviderIconName = (typeof PROVIDER_ICON_NAMES)[number];

/** The drawn icon of each name. */
const ICONS: Readonly<Record<ProviderIconName, LucideIcon>> = {
  key: KeyRound,
  building: Building2,
  gamepad: Gamepad2,
  shield: Shield,
  users: UsersRound,
  globe: Globe,
};

/**
 * Returns the drawn icon of a sign-in button's icon name.
 *
 * @example
 * ```ts
 * providerIcon("building"); // Building2
 * providerIcon("rocket");   // LogIn, the generic sign-in icon
 * ```
 *
 * @param name - the name the server sent, or `null`
 * @returns the icon; the generic sign-in icon for a name this shell does not know
 */
export function providerIcon(name: string | null | undefined): LucideIcon {
  return name !== null && name !== undefined && Object.hasOwn(ICONS, name) ? ICONS[name as ProviderIconName] : LogIn;
}
