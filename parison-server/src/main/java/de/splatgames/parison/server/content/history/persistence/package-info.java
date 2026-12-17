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
 * The stored content history, table {@code content_change}.
 *
 * <p>A row is added per changed property, continued while the same person keeps editing it, and removed by pruning
 * or with its document. Rows are written in JDBC batches and read with fixed statements, so the tests can check the
 * plan of each statement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.history.persistence.ContentChangeStore
 * @see de.splatgames.parison.server.content.history.persistence.ContentChangeRow
 */
package de.splatgames.parison.server.content.history.persistence;
