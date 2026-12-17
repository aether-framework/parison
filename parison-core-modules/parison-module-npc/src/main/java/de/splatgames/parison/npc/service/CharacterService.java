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

package de.splatgames.parison.npc.service;

import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.npc.api.Characters;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The {@link Characters} service for one call: it reads the characters, archetypes and cast the caller's person may
 * see, as the call's documents hold them.
 *
 * <p>A character's resolved values are its own values with every value it leaves empty taken from the archetypes it
 * inherits from. When the cast switches relations or social off, those values come back empty, while the stored
 * data stays untouched: switching on again shows them as they were.
 *
 * <p>Instances are thread-safe: they only read the call's immutable documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterService implements Characters {

    /**
     * The documents of the call.
     */
    @NotNull
    private final ProjectDocuments documents;

    /**
     * The aspect inheritance rule of the modules enabled in the project, by payload type id.
     */
    @NotNull
    private final Predicate<String> inheritable;

    /**
     * Creates the service over a call's documents, every aspect type inheritable.
     *
     * @param documents the documents the caller may see
     */
    CharacterService(@NotNull final ProjectDocuments documents) {
        this(documents, type -> true);
    }

    /**
     * Creates the service over a call's documents and an aspect inheritance rule.
     *
     * @param documents   the documents the caller may see
     * @param inheritable says by the aspect payload type id whether an archetype passes the aspect on
     */
    CharacterService(@NotNull final ProjectDocuments documents, @NotNull final Predicate<String> inheritable) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.inheritable = Objects.requireNonNull(inheritable, "inheritable");
    }

    /**
     * Opens the service for a call; the module declares this as the service's provider.
     *
     * @param call the call
     * @return the service
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @NotNull
    public static Characters open(@NotNull final ServiceCall call) {
        Objects.requireNonNull(call, "call");
        return new CharacterService(call.documents(), inheritable(call.extensions()));
    }

    /**
     * Returns the aspect inheritance rule of contributed aspects: an aspect type its module declares not inheritable
     * comes only from the document itself; every other type, a type no enabled module contributes included, is
     * inherited.
     *
     * @param extensions the contributions of the modules enabled in the project
     * @return the rule, by payload type id
     * @throws NullPointerException if {@code extensions} is {@code null}
     */
    @NotNull
    public static Predicate<String> inheritable(@NotNull final Extensions extensions) {
        final Set<String> notInherited = new HashSet<>();
        for (final Contributed<CharacterAspect> aspect : Objects.requireNonNull(extensions, "extensions")
                .of(NpcApi.ASPECTS)) {
            if (!aspect.extension().inheritable()) {
                notInherited.add(aspect.extension().type().id());
            }
        }
        return type -> !notInherited.contains(type);
    }

    /**
     * Returns the characters of the project, in the order the documents list them.
     *
     * @return the characters, archetypes not included
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<CharacterRef> characters() {
        return this.documents.documents(NpcApi.CHARACTER).stream()
                .map(document -> new CharacterRef(DocumentRef.of(document.id()))).toList();
    }

    /**
     * Returns a character's values with everything it inherits resolved and the cast's switches applied.
     *
     * @param character the character
     * @return the values, or empty if there is no such character the caller may see
     * @throws NullPointerException if {@code character} is {@code null}
     */
    @NotNull
    @Override
    public Optional<CharacterValues> resolved(@NotNull final CharacterRef character) {
        final String id = Objects.requireNonNull(character, "character").character().id();
        final Optional<CharacterContent> content = this.documents.documents(NpcApi.CHARACTER).stream()
                .filter(document -> document.id().equals(id)).map(ProjectDocument::content).findFirst();
        if (content.isEmpty()) {
            return Optional.empty();
        }
        final CharacterValues values = Inheritance.resolve(id, content.get(), Archetypes.of(this.documents)).values();
        return Optional.of(switched(values, cast(this.documents)));
    }

    /**
     * Returns a character's aspect of one type, resolved with the inheritance rule of the enabled modules.
     *
     * @param character the character
     * @param type      the aspect's payload type
     * @return the aspect, or empty
     */
    @NotNull
    @Override
    public Optional<ContributedPayload> aspect(@NotNull final CharacterRef character,
                                               @NotNull final PayloadType type) {
        final String id = Objects.requireNonNull(character, "character").character().id();
        Objects.requireNonNull(type, "type");
        return this.documents.documents(NpcApi.CHARACTER).stream().filter(document -> document.id().equals(id))
                .findFirst().flatMap(document -> ContributedPayload.find(Inheritance.resolve(id, document.content(),
                        Archetypes.of(this.documents), this.inheritable).aspects(), type));
    }

    /**
     * Returns the project's cast, or the starting cast when there is none yet.
     *
     * @param documents the documents
     * @return the cast
     */
    @NotNull
    public static CastContent cast(@NotNull final ProjectDocuments documents) {
        return documents.documents(NpcApi.CAST).stream().map(ProjectDocument::content).findFirst()
                .orElse(CastContent.INITIAL);
    }

    /**
     * Empties the values a cast switches off.
     *
     * @param values the values
     * @param cast   the cast
     * @return the values as the cast shows them
     */
    @NotNull
    public static CharacterValues switched(@NotNull final CharacterValues values, @NotNull final CastContent cast) {
        if (cast.relations() && cast.social()) {
            return values;
        }
        return new CharacterValues(values.name(), values.description(), values.role(), values.homes(),
                values.appearance(), values.portraits(), values.schedule(),
                cast.relations() ? values.relations() : Optional.empty(),
                cast.social() ? values.social() : Optional.empty(), values.walkSpeed());
    }
}
