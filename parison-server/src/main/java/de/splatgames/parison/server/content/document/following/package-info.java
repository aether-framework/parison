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
 * Keeps the documents that hold rows for other documents in step with the content of those, through each type's
 * {@link de.splatgames.parison.module.api.document.write.ContentFollower}.
 *
 * <p>{@link de.splatgames.parison.server.content.document.following.ContentFollowing} hears every write of content
 * through {@link de.splatgames.parison.server.common.change.DocumentWritten} and follows all of a transaction's
 * writes once, right before it commits;
 * {@link de.splatgames.parison.server.content.document.following.FollowingPass} does the work. What could not be
 * followed then is kept in the table {@code owed_following} and settled by
 * {@link de.splatgames.parison.server.content.document.following.OwedFollowing} in the background, after a restart
 * too. A write never waits for, and is never refused by, any of it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.content.document.following;
