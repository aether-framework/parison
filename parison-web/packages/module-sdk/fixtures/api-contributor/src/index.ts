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
 * The entry of the contributor fixture: one contribution to the host's slot.
 *
 * @packageDocumentation
 */

import { contribute, defineModule } from "@parison/module-sdk";
import type { Badge } from "@parison-api/fixture.host";

/** The contribution's value, checked against the host's published type. */
const STAR: Badge = {
  title: "badge.star",
  load: async () => (await import("./StarBadge.tsx")).StarBadge,
};

export default defineModule({
  id: "fixture.contributor",
  views: [],
  contributions: [contribute("fixture.host/badges@1", "star", STAR)],
});
