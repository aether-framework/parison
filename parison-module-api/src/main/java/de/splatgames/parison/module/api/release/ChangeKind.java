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

package de.splatgames.parison.module.api.release;

/**
 * What kind of change a release entry describes, which decides its icon and word in the changelog.
 *
 * <p>The kinds are few on purpose: every kind is one more icon and one more word in every language, and people scan a
 * short list faster. A removal or a deprecation is {@link #CHANGED}, or {@link #ACTION_NEEDED} when someone has to do
 * something about it, with words that say so; a closed weakness is {@link #SECURITY}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseSpec#entry(ChangeKind, String)
 * @see ReleaseEntry#kind()
 */
public enum ChangeKind {

    /**
     * Something people can do now that they could not do before.
     */
    NEW,

    /**
     * Something people could do before works better now: faster, clearer, with fewer steps.
     */
    IMPROVED,

    /**
     * Something that did not work as it should works now.
     */
    FIXED,

    /**
     * Something works differently now, or is gone, and people who knew it should know.
     */
    CHANGED,

    /**
     * A weakness was closed, such as data a person could reach that was not theirs.
     *
     * <p>Parison shows every such entry to the server's administrators on the server's page of modules, apart from the
     * other entries, even when nothing has to be done: an administrator decides how soon to update. Name the
     * weakness plainly and say whom it concerned; never describe how to use it.
     */
    SECURITY,

    /**
     * Someone has to act because of the release, such as an administrator who updates an engine's import after an
     * export format changed.
     *
     * <p>Parison lists every such entry for the server's administrators until one of them marks it done, whatever
     * else the entry's audience is. The entry names at least one audience, so its declaration says who is concerned.
     */
    ACTION_NEEDED
}
