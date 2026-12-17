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
package de.splatgames.parison.server.content.document.following;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.server.content.document.service.DocumentRewriter;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * One owner of a pass, with what is known of its content and what became of it.
 *
 * <p>A module looks at the content on another thread, where the database must not be read. The content is therefore
 * read by the pass, and only if a module asks for it: until then, asking answers {@link Unread}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Subject {

    /**
     * The owner.
     */
    @NotNull
    final UUID id;

    /**
     * Its version, or {@code -1} if this transaction wrote it.
     */
    final long version;

    /**
     * Its type, or {@code null} if its module is not at work in the project.
     */
    @Nullable
    final DocumentDefinition<?> definition;

    /**
     * Its content before the write, or {@code null} if that does not matter.
     */
    @Nullable
    private final JsonNode earlier;

    /**
     * Decodes content.
     */
    @NotNull
    private final DocumentRewriter rewriter;

    /**
     * Returns the content as it is stored now in the current data version, or {@code null} until it was read.
     */
    @Nullable
    private Supplier<JsonNode> stored;

    /**
     * The owner as it is stored now.
     */
    @Nullable
    private OwnerDocument now;

    /**
     * The owner as it was before the write, or {@code null} if that does not matter.
     */
    @Nullable
    private OwnerDocument before;

    /**
     * Whether it is followed even if nothing that matters changed.
     */
    private boolean forced;

    /**
     * Whether something about it is still to be followed.
     */
    private boolean owed;

    /**
     * Whether trying again shortly is worth it.
     */
    private boolean soon;

    /**
     * Creates the subject.
     *
     * @param id         the owner
     * @param version    its version, or {@code -1} if this transaction wrote it
     * @param definition its type, or {@code null} if its module is not at work in the project
     * @param earlier    its content before the write, or {@code null} if that does not matter
     * @param rewriter   decodes content
     */
    Subject(@NotNull final UUID id, final long version, @Nullable final DocumentDefinition<?> definition,
            @Nullable final JsonNode earlier, @NotNull final DocumentRewriter rewriter) {
        this.id = id;
        this.version = version;
        this.definition = definition;
        this.earlier = earlier;
        this.rewriter = rewriter;
        this.renew();
    }

    /**
     * Notes how the owner is stored.
     *
     * @param content returns the content in the current data version; called on the thread of a module's call
     */
    void read(@NotNull final Supplier<JsonNode> content) {
        this.stored = content;
        this.renew();
    }

    /**
     * Forgets what was decoded, because a call that was left behind may still use it.
     */
    void renew() {
        if (this.definition == null) {
            return;
        }
        final DocumentDefinition<?> type = this.definition;
        final DocumentRef ref = DocumentRef.of(this.id.toString());
        final Supplier<JsonNode> source = this.stored;
        this.now = new OwnerDocument(ref, type.type(), () -> {
            if (source == null) {
                throw new Unread();
            }
            return this.rewriter.decode(type, source.get());
        });
        final JsonNode was = this.earlier;
        this.before = was == null ? null : new OwnerDocument(ref, type.type(), () -> this.rewriter.decode(type, was));
    }

    /**
     * Returns the owner as it is stored now.
     *
     * @return the document
     */
    @NotNull
    OwnerDocument now() {
        return Objects.requireNonNull(this.now, "now");
    }

    /**
     * Returns the owner as it was before the write.
     *
     * @return the document, or {@code null} if the owner is followed whatever it said before
     */
    @Nullable
    OwnerDocument before() {
        return this.forced ? null : this.before;
    }

    /**
     * Has the owner followed even if nothing that matters changed.
     */
    void force() {
        this.forced = true;
    }

    /**
     * Notes that something about the owner is still to be followed.
     *
     * @param shortly whether trying again shortly is worth it
     */
    void owe(final boolean shortly) {
        this.owed = true;
        this.soon |= shortly;
    }

    /**
     * Tells whether something about the owner is still to be followed.
     *
     * @return whether it is owed
     */
    boolean owed() {
        return this.owed;
    }

    /**
     * Tells whether trying again shortly is worth it.
     *
     * @return whether it is
     */
    boolean soon() {
        return this.soon;
    }

    /**
     * Says that a module asked for content the pass has not read yet.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Unread extends RuntimeException {

        /**
         * The serial version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the signal.
         */
        Unread() {
            super("The content is not read yet", null, false, false);
        }
    }
}
