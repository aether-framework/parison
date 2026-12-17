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
 * Events about changed documents that other parts of the server react to after the change committed.
 *
 * <p>{@link de.splatgames.parison.server.common.change.DocumentsChanged} is published by whatever writes documents
 * stored in parts outside the live channel: saves of parts, whole saves, restores, deletions and the trash. The live
 * channel listens and tells the people who have those documents open to read them again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.common.change.DocumentsChanged
 */
package de.splatgames.parison.server.common.change;
