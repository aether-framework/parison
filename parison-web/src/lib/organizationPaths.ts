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
 * Where the organizations live for a person: a server administrator manages every organization of the server, so
 * they find them among the Server places; everyone else finds the organizations they belong to from their account
 * menu.
 *
 * @packageDocumentation
 */

/**
 * Returns the path of the organizations, or of one of them, for a person.
 *
 * @example
 * ```ts
 * organizationPath(true, "starfall"); // "/server/organizations/starfall"
 * organizationPath(false); // "/organizations"
 * ```
 *
 * @param administrator - whether the person is a server administrator
 * @param slug - the organization's short name, or nothing for the list
 * @returns the path
 */
export function organizationPath(administrator: boolean, slug?: string): string {
  const base = administrator ? "/server/organizations" : "/organizations";
  return slug === undefined ? base : `${base}/${encodeURIComponent(slug)}`;
}
