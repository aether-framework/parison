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

package de.splatgames.parison.server.content.document.service.parts;

import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.server.content.document.service.DocumentService;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * One live edit of the parts of a document, computed while the document's row is locked: it reads the parts it
 * changes and returns their new content.
 *
 * <p>{@link DocumentService#applyLive} calls it once, inside the transaction that then stores what it returns, so
 * nobody can change the parts it read in between. To refuse the edit it throws a {@link Rejection}, which rolls the
 * transaction back and reaches the client as the reason.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentService#applyLive
 */
@FunctionalInterface
public interface LivePartsEdit {

    /**
     * Computes the edit.
     *
     * @param context the document's declaration, head and parts
     * @return the new content per key; {@code null} removes the part; keys not named stay as they are
     * @throws Rejection if the edit is refused
     */
    @NotNull
    Map<String, JsonNode> apply(@NotNull final Context context);

    /**
     * What an edit sees of the locked document.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Context {

        /**
         * One stored state of a part.
         *
         * @param revision the document version that wrote it
         * @param others   whether somebody else than the acting person wrote it, an agent included, or nobody can tell
         *                 any more who did
         * @param readable whether its content is in the current data version
         * @param content  the content, or {@code null} where the part was removed or is not readable
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record State(long revision, boolean others, boolean readable, @Nullable JsonNode content) {
        }

        /**
         * Returns the declaration of the document type's parts.
         *
         * @return the declaration
         */
        @NotNull
        DocumentParts<?, ?> parts();

        /**
         * Returns the head in the current data version.
         *
         * @return the head
         */
        @NotNull
        JsonNode head();

        /**
         * Returns the document's version as it was locked, before the edit.
         *
         * @return the version
         */
        long version();

        /**
         * Reads parts in the current data version.
         *
         * @param keys the keys
         * @return the content of the parts that exist, by key; absent parts are missing
         */
        @NotNull
        @Unmodifiable
        Map<String, JsonNode> read(@NotNull final Collection<String> keys);

        /**
         * Finds the parts somebody else than the acting person wrote after a document version, without loading them.
         *
         * @param keys the keys
         * @param seen the version
         * @return the keys of those parts, sorted
         */
        @NotNull
        @Unmodifiable
        Set<String> contested(@NotNull final Collection<String> keys, final long seen);

        /**
         * Returns the states of one part after a document version.
         *
         * @param key   the key
         * @param seen  the version
         * @param limit the most states to load, at least 1; as many returned means that there may be more
         * @return the state at the version, if there was one, and those after it, in order
         */
        @NotNull
        @Unmodifiable
        List<State> later(@NotNull final String key, final long seen, final int limit);

        /**
         * Lists the keys that start with a prefix.
         *
         * @param prefix the prefix, such as {@code spots/markers/}
         * @return the keys, sorted
         */
        @NotNull
        @Unmodifiable
        List<String> keys(@NotNull final String prefix);

        /**
         * Replaces the head in the same save as the parts the edit returns, such as a counter a stamp of a created
         * object raised.
         *
         * <p>The head is checked with the head codec and stored in its canonical encoding; a head equal to the stored
         * one is not written. A later call replaces an earlier one.
         *
         * @param head the head after the edit, in the current data version
         */
        void writeHead(@NotNull final JsonNode head);

        /**
         * Tells whether a document the acting person sees refers to a target, as "used in" would list it, leaving out
         * the references this document's own leaving objects hold.
         *
         * <p>A reference in one of this document's object buckets belongs to the object whose id is the first segment
         * of its path; when that object is among {@code leaving}, the reference goes with it and does not count. Every
         * other reference, of this document or another, counts.
         *
         * @param kind    the reference kind's id, such as {@code core.map/location}
         * @param target  the target id
         * @param leaving the stable ids of this document's objects the edit deletes
         * @return {@code true} if at least one document the person sees holds such a reference that stays
         */
        boolean referenced(@NotNull final String kind,
                           @NotNull final String target,
                           @NotNull final Set<String> leaving);
    }

    /**
     * Refuses a live edit with a reason the client receives.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Rejection extends RuntimeException {

        /**
         * The class's serial version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates a rejection.
         *
         * @param reason the reason: lower-case words joined by hyphens
         */
        public Rejection(@Nullable final String reason) {
            super(reason, null, false, false);
        }

        /**
         * Returns the reason.
         *
         * @return the reason, or {@code refused} if none was given
         */
        @NotNull
        public String reason() {
            final String message = this.getMessage();
            return message == null ? "refused" : message;
        }
    }
}
