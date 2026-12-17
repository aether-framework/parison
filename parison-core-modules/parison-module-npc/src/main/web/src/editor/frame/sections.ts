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
 * The sections of the character editor, in the order of its tabs.
 *
 * @packageDocumentation
 */

/**
 * The sections, in order: who the character is, how it looks and spends its day, the team's fields, what other
 * modules keep on it, whom it knows, and its social values.
 */
export const SECTIONS = ["profile", "look", "day", "fields", "aspects", "relations", "social"] as const;

/** A section of the editor. */
export type Section = (typeof SECTIONS)[number];
