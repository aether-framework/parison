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
 * Rules a document type sets for who changes and who sees what in its documents.
 *
 * <p>An {@link de.splatgames.parison.module.api.document.write.EditGuard} refuses changes that break the type's own
 * rules, told by an {@link de.splatgames.parison.module.api.document.write.EditSource} which module produced them,
 * and a {@link de.splatgames.parison.module.api.document.write.ProjectGuard} does the same with the project's other
 * documents at hand, as a {@link de.splatgames.parison.module.api.document.write.GuardedEdit} carries them; a
 * {@link de.splatgames.parison.module.api.document.write.WriteDelegate} hands the right to write some values to the
 * people who may change another document; a {@link de.splatgames.parison.module.api.document.write.RowVisibility}
 * lets rows follow the visibility of the documents they belong to; a
 * {@link de.splatgames.parison.module.api.document.write.LettingGo} rule keeps a document whole when others it is
 * built on are deleted; an {@link de.splatgames.parison.module.api.document.write.OwnerFollower} and a
 * {@link de.splatgames.parison.module.api.document.write.ContentFollower} keep the rows a document holds for others in
 * step with the lives and the content of those. Each is declared on a
 * {@link de.splatgames.parison.module.api.document.DocumentSpec} and applied by Parison on every write and read of a
 * document stored whole.
 *
 * <p>Sources are immutable and thread-safe; the rules are as thread-safe as the module's code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.module.api.document.write;
