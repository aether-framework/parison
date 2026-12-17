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
package de.splatgames.parison.module.api.document.write;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps a document in step with the content of the documents it holds rows for, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#followsContent(ContentFollower)}.
 *
 * <p>An {@link OwnerFollower} hears that an owner was trashed, restored or removed; a content follower hears what an
 * owner says. A translation table that keeps the lines of a dialogue has to gain a row when a line is added and set
 * one aside when a line is cut, whoever wrote the dialogue: a person in its editor, an agent, a module's action, an
 * import, a restored version or a deletion taken back. Parison calls the follower on all of these paths, at the end
 * of the transaction that stores the owner, and stores what it returns together with the owner.
 * {@snippet lang=java :
 * public final class SheetFollower implements ContentFollower<Sheet, SheetFollower.Lines> {
 *
 *     public record Lines(Map<String, String> texts) { }
 *
 *     public Optional<Lines> part(StoredDocument owner, Extensions extensions) {
 *         return owner.content(StoryTypes.DIALOGUE).map(dialogue -> new Lines(dialogue.lines()));
 *     }
 *
 *     public Sheet follow(Sheet sheet, DocumentRef owner, Lines lines) {
 *         return sheet.inStepWith(owner, lines.texts());
 *     }
 * }
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #part} says what of an owner matters. Parison compares the parts of the content before and after a
 *       change with {@link Object#equals}; equal parts end it there, and no document of the following type is read.
 *       Keep the part small and leave out what the rows do not depend on.</li>
 *   <li>An empty part says the owner is none of this type's business, and its rows stay as they are. An owner that has
 *       lost its last row returns a part without rows instead, so the rows it had are set aside.</li>
 *   <li>{@link #follow} is pure and idempotent: it may be called again with a part it has already followed and then
 *       returns {@code content} or an equal value. It is called for every document of the type in the project, also
 *       for one that never heard of the owner.</li>
 *   <li>Never drop or change what a person wrote. A row whose place is gone is set aside, not deleted.</li>
 *   <li>The other way round, a row a person removed by hand stays removed for as long as the part of its owner stays
 *       equal; Parison does not check the rows behind a person's back. The row comes back when the part changes, when
 *       an action asks for it with {@link de.splatgames.parison.module.api.tool.edit.ToolEdits#follow}, or when the
 *       whole project is followed again (see below). A type that wants a removal to last keeps a mark for it in its
 *       content.</li>
 *   <li>The change is the platform's, not a person's edit: the type's guards are not asked, and the change is recorded
 *       in the document's history under the person whose change of the owner caused it, and the agent that acted
 *       for that person, also when it is stored later. Nobody is named when a module's change caused it. It is not
 *       followed in turn.</li>
 * </ul>
 *
 * <h2>When it fails</h2>
 * <p>A follower never stands in the way of the owner's change. When it throws, when an owner cannot be read, or when
 * someone else is storing the following document at that moment, the owner is stored all the same and kept as owed.
 * Parison tries it again in the background within moments, eight times with growing pauses, and then every ten
 * minutes until it succeeds, also after a restart. An owner stored in parts, such
 * as a map, is always followed shortly after its change, since reading it whole would slow every stroke. Parison also
 * follows every owner of a project again when modules that declare a follower or contribute to a project come, go or
 * change their version, and when a document of the following type is added to a project.
 *
 * <h2>Time</h2>
 * <p>A person waits for the save a follower is called in. All followers of a save together get 250 milliseconds unless
 * the server is set up otherwise; what is not done by then is owed and finished in the background, where one call may
 * take ten seconds. A call that takes longer is interrupted and its result ignored. Java cannot stop a thread that
 * ignores the interruption: Parison leaves it behind and does not call the follower again for that project until it
 * returns. So compute, and nothing else: no files, no network, no locks, no waiting.
 *
 * <p>A follower is called from any thread, by several at once, and never on the thread of the request: nothing bound
 * to a thread, such as the person acting or the transaction, is there.
 *
 * @param <T> the Java type of the document content
 * @param <P> what of an owner matters, a record compared by its values
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface ContentFollower<T, P extends Record> {

    /**
     * Returns what of an owner the rows depend on.
     *
     * @param owner      the owner, with the content to look at
     * @param extensions the contributions of the modules enabled in the project, for a type that learns from other
     *                   modules where their texts are; when one of them fails, the owner is followed another time
     * @return the part, or empty if documents of the type never hold rows for this owner
     */
    @NotNull
    Optional<P> part(@NotNull final StoredDocument owner, @NotNull final Extensions extensions);

    /**
     * Returns the content in step with an owner.
     *
     * @param content the stored content
     * @param owner   the owner
     * @param part    what of the owner matters, as it is stored now
     * @return the content to store; {@code content} or an equal value if it is in step already
     */
    @NotNull
    T follow(@NotNull final T content, @NotNull final DocumentRef owner, @NotNull final P part);
}
