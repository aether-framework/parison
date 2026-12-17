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
 * The badge component of the contributor fixture.
 *
 * @packageDocumentation
 */

import type { BadgeProps } from "@parison-api/fixture.host";
import type { ReactElement } from "react";

/**
 * Draws the badge.
 *
 * @param props - the label to show
 * @returns the badge
 */
export function StarBadge(props: BadgeProps): ReactElement {
  return <span className="star-badge">{props.label}</span>;
}
