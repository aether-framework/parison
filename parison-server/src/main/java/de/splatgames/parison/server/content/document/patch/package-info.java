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
 * Base-checked changes of single values in whole documents: how an agent changes a translation table without a merge
 * of its own.
 *
 * <p>Each {@link de.splatgames.parison.server.content.document.patch.PathEdit} names one value by its path, the value
 * the agent read there (its base) and the value to write.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Per value: the edit is applied when the current value equals the base, counts as already done when the current
 *       value equals the new one, and is refused otherwise, naming who changed it meanwhile.</li>
 *   <li>All or nothing: when any value is refused, no document changes.</li>
 *   <li>A patch is stored through the documents' existing versioned save, so history, references, live viewers and
 *       held conflicts in people's open tabs see it like any other save; a person's unsaved edit to the same value
 *       becomes a conflict naming the agent, never a silent overwrite.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.content.document.patch;
