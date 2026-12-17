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

import de.splatgames.parison.module.api.testing.ReleaseCheck;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Whom a release entry concerns, as its declaration names it, and the one rule that decides whether it concerns a
 * person.
 *
 * <p>{@link #concerns(Reader)} is the rule Parison applies to every person in a project and
 * {@link ReleaseCheck#concerning(String...)} applies in a module's tests:
 * <ol>
 *   <li>An entry {@linkplain #everyone() for everyone} concerns everyone, viewers included.</li>
 *   <li>Otherwise it never concerns a viewer.</li>
 *   <li>An entry that names {@linkplain #activities() activities} concerns a person who does one of them; one that
 *       names {@linkplain #documentTypes() document types} a person who works with one of them; one that names both
 *       a person who fits either.</li>
 *   <li>An entry that names none of these concerns a person who does any activity of its owner, or anyone when its
 *       owner declares no activities, unless it names {@linkplain #administrators() administrators}: an entry for
 *       administrators alone concerns nobody in a project and is shown on the server's page of modules.</li>
 * </ol>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseEntrySpec#forActivities(String...)
 */
public final class ReleaseAudience {

    /**
     * The activity ids, in declaration order.
     */
    @NotNull
    private final List<String> activities;

    /**
     * The document type names, in declaration order.
     */
    @NotNull
    private final List<String> documentTypes;

    /**
     * Whether the entry concerns the server's administrators.
     */
    private final boolean administrators;

    /**
     * Whether the entry concerns everyone, viewers included.
     */
    private final boolean everyone;

    /**
     * Creates an audience from checked parts.
     *
     * @param activities     the activity ids
     * @param documentTypes  the document type names
     * @param administrators whether the entry concerns administrators
     * @param everyone       whether the entry concerns everyone
     */
    ReleaseAudience(@NotNull final List<String> activities,
                    @NotNull final List<String> documentTypes,
                    final boolean administrators,
                    final boolean everyone) {
        this.activities = List.copyOf(activities);
        this.documentTypes = List.copyOf(documentTypes);
        this.administrators = administrators;
        this.everyone = everyone;
    }

    /**
     * Returns the activities the entry names.
     *
     * @return the ids of activities of the entry's module, in declaration order; empty if it names none
     */
    @NotNull
    @Unmodifiable
    public List<String> activities() {
        return this.activities;
    }

    /**
     * Returns the document types the entry names.
     *
     * @return the names within the module of the entry's document types, in declaration order; empty if it names
     *         none
     */
    @NotNull
    @Unmodifiable
    public List<String> documentTypes() {
        return this.documentTypes;
    }

    /**
     * Tells whether the entry concerns the server's administrators.
     *
     * @return {@code true} if it names them
     */
    public boolean administrators() {
        return this.administrators;
    }

    /**
     * Tells whether the entry concerns everyone, viewers included.
     *
     * @return {@code true} if it is for everyone
     */
    public boolean everyone() {
        return this.everyone;
    }

    /**
     * Tells whether the entry names no audience, so the rule for no audience applies.
     *
     * @return {@code true} if it names no activity, no document type, no administrators and not everyone
     */
    public boolean unnamed() {
        return this.activities.isEmpty() && this.documentTypes.isEmpty() && !this.administrators && !this.everyone;
    }

    /**
     * Tells whether the entry concerns a person in a project where its module is turned on.
     *
     * @param reader what the person does there
     * @return whether the entry concerns them, by the rule of the class description
     * @throws NullPointerException if {@code reader} is {@code null}
     */
    public boolean concerns(@NotNull final Reader reader) {
        Objects.requireNonNull(reader, "reader");
        if (this.everyone) {
            return true;
        }
        if (reader.viewer()) {
            return false;
        }
        if (!this.activities.isEmpty() || !this.documentTypes.isEmpty()) {
            return !Collections.disjoint(this.activities, reader.activities())
                    || !Collections.disjoint(this.documentTypes, reader.documentTypes());
        }
        if (this.administrators) {
            return false;
        }
        return !reader.activities().isEmpty() || !reader.ownerHasActivities();
    }

    /**
     * Describes the audience.
     *
     * @return for example {@code ReleaseAudience[activities=[paint-maps], documentTypes=[], administrators]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ReleaseAudience[activities=" + this.activities + ", documentTypes=" + this.documentTypes
                + (this.administrators ? ", administrators" : "") + (this.everyone ? ", everyone" : "") + "]";
    }

    /**
     * What a person does in a project, as far as one owner's entries ask: the facts
     * {@link ReleaseAudience#concerns(Reader)} decides on.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param activities         the ids of the owner's activities the person chose in the project
     * @param documentTypes      the names of the owner's document types the person works with: the areas of their
     *                           activities, and the types of which the project holds documents
     * @param viewer             whether the person only reads the project
     * @param ownerHasActivities whether the owner declares any activity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Reader(@NotNull @Unmodifiable Set<String> activities,
                         @NotNull @Unmodifiable Set<String> documentTypes,
                         boolean viewer,
                         boolean ownerHasActivities) {

        /**
         * Validates the components and copies the sets.
         *
         * @throws NullPointerException if a set is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Reader {
            activities = Set.copyOf(Objects.requireNonNull(activities, "activities"));
            documentTypes = Set.copyOf(Objects.requireNonNull(documentTypes, "documentTypes"));
        }
    }
}
