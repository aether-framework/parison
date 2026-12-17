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


package de.splatgames.parison.npc.inherit;

import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Resolves what characters and archetypes inherit, and keeps archetypes from inheriting from themselves.
 *
 * <p>The effective value of a slot is the document's own value if it has one, else the value of the nearest archetype
 * of its chain that has one: scalars and texts one by one, lists and maps whole, aspects per payload type and team
 * fields per field id. Resolution only reads; nothing an archetype changes alters a value a character holds itself.
 * An aspect type that its module declares not inheritable comes only from the document itself: pass the rule to
 * {@link #resolve(String, CharacterContent, Archetypes, Predicate)}.
 *
 * <p>A chain is walked once per archetype. When it reaches an archetype a second time (a loop that two saves made at
 * the same time, each of them fine on its own) or names one that is missing, the walk stops there, keeps what it
 * found so far and reports the {@link Break}. Resolution therefore always ends, after at most one step per archetype
 * of the project.
 *
 * <pre>{@code
 * Resolution mira = Inheritance.resolve(miraId, miraContent, Archetypes.of(context.documents()));
 * Optional<?> role = Slot.ROLE.of(mira.values());   // own role, or the archetype's
 * String from = mira.valueFrom().get(Slot.ROLE);   // miraId, or the archetype's id
 * }</pre>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Inheritance {

    /**
     * Not instantiable.
     */
    private Inheritance() {
    }

    /**
     * Resolves a character's or an archetype's effective values, every aspect type inheritable.
     *
     * <p>Use it where the resolved aspects are not read; where they are, pass the aspect rule to
     * {@link #resolve(String, CharacterContent, Archetypes, Predicate)}.
     *
     * @param id         the document's id; an archetype that the chain reaches again under this id closes a loop
     * @param content    the document's content
     * @param archetypes the project's archetypes
     * @return the resolution
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Resolution resolve(@NotNull final String id,
                                     @NotNull final CharacterContent content,
                                     @NotNull final Archetypes archetypes) {
        return resolve(id, content, archetypes, type -> true);
    }

    /**
     * Resolves a character's or an archetype's effective values, aspects by an inheritance rule.
     *
     * <p>An aspect whose type the rule refuses is resolved only from the document itself; the same aspect held by an
     * archetype of the chain is left out, and so is its origin. Values and team fields resolve as always. An aspect
     * type the rule does not know, such as one of a module that is not installed, should count as inheritable, so
     * that its data still reaches the characters.
     *
     * <pre>{@code
     * Set<PayloadType> notInherited = new HashSet<>();
     * for (Contributed<CharacterAspect> aspect : context.extensions().of(NpcApi.ASPECTS)) {
     *     if (!aspect.extension().inheritable()) {
     *         notInherited.add(aspect.extension().type());
     *     }
     * }
     * Resolution mira = Inheritance.resolve(miraId, miraContent, archetypes,
     *         type -> notInherited.stream().noneMatch(each -> each.id().equals(type)));
     * }</pre>
     *
     * @param id          the document's id; an archetype that the chain reaches again under this id closes a loop
     * @param content     the document's content
     * @param archetypes  the project's archetypes
     * @param inheritable says by the aspect payload type id whether an archetype passes the aspect on
     * @return the resolution
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    public static Resolution resolve(@NotNull final String id,
                                     @NotNull final CharacterContent content,
                                     @NotNull final Archetypes archetypes,
                                     @NotNull final Predicate<String> inheritable) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(archetypes, "archetypes");
        Objects.requireNonNull(inheritable, "inheritable");
        final List<String> holderIds = new ArrayList<>();
        final List<CharacterContent> holders = new ArrayList<>();
        holderIds.add(id);
        holders.add(content);
        final Set<String> seen = new HashSet<>();
        seen.add(id);
        Break broken = null;
        Optional<ArchetypeRef> next = content.inherits();
        while (next.isPresent()) {
            final String archetype = next.get().archetype().id();
            // Looked up first: a character naming itself names no archetype, so it is missing, not a loop.
            final Optional<CharacterContent> found = archetypes.find(archetype);
            if (found.isEmpty()) {
                broken = new Break(Break.Kind.MISSING, archetype);
                break;
            }
            if (!seen.add(archetype)) {
                broken = new Break(Break.Kind.CYCLE, archetype);
                break;
            }
            holderIds.add(archetype);
            holders.add(found.get());
            next = found.get().inherits();
        }

        CharacterValues values = CharacterValues.INHERIT_ALL;
        final Map<Slot, String> valueFrom = new EnumMap<>(Slot.class);
        for (final Slot slot : Slot.values()) {
            for (int index = 0; index < holders.size(); index++) {
                final Optional<?> value = slot.of(holders.get(index).values());
                if (value.isPresent()) {
                    values = slot.with(values, value);
                    valueFrom.put(slot, holderIds.get(index));
                    break;
                }
            }
        }
        final List<ContributedPayload> aspects = new ArrayList<>();
        final Map<String, String> aspectFrom = new LinkedHashMap<>();
        final Map<String, JsonNode> fields = new LinkedHashMap<>();
        final Map<String, String> fieldFrom = new LinkedHashMap<>();
        for (int index = 0; index < holders.size(); index++) {
            final String holder = holderIds.get(index);
            for (final ContributedPayload aspect : holders.get(index).aspects()) {
                if (index > 0 && !inheritable.test(aspect.type().id())) {
                    continue;
                }
                if (aspectFrom.putIfAbsent(aspect.type().id(), holder) == null) {
                    aspects.add(aspect);
                }
            }
            holders.get(index).fields().forEach((field, value) -> {
                if (fieldFrom.putIfAbsent(field, holder) == null) {
                    fields.put(field, value);
                }
            });
        }
        return new Resolution(values, aspects, fields, valueFrom, aspectFrom, fieldFrom,
                holderIds.subList(1, holderIds.size()), Optional.ofNullable(broken));
    }

    /**
     * Says why a change of what an archetype inherits from may not be stored: when the archetype would come to
     * inherit from itself, directly or through others.
     *
     * <p>Only a change of {@code inherits} is judged, so a document whose chain is already broken by a loop that two
     * saves made at once can still be edited, and the loop can be cut by changing any archetype of it. A chain that
     * reaches a loop the archetype is not part of is allowed; resolution reports it.
     *
     * @param id         the archetype's id
     * @param before     the content stored now
     * @param after      the content the change would store
     * @param archetypes the project's archetypes as the writer sees them; the archetype itself is read as
     *                   {@code after}
     * @return the sentence to show, ending with "Nothing was changed.", or {@code null} if the change may be stored
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static String refusal(@NotNull final String id,
                                 @NotNull final CharacterContent before,
                                 @NotNull final CharacterContent after,
                                 @NotNull final Archetypes archetypes) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(archetypes, "archetypes");
        if (Objects.requireNonNull(before, "before").inherits().equals(
                Objects.requireNonNull(after, "after").inherits())) {
            return null;
        }
        final Archetypes seen = other -> other.equals(id) ? Optional.of(after) : archetypes.find(other);
        final Optional<Break> broken = resolve(id, after, seen).broken();
        if (broken.isPresent() && broken.get().kind() == Break.Kind.CYCLE && broken.get().archetype().equals(id)) {
            return "An archetype cannot inherit from itself, not even through other archetypes; choose an archetype"
                    + " that does not inherit from this one. Nothing was changed.";
        }
        return null;
    }

    /**
     * Makes an inherited value the document's own: a copy of the value the resolution shows, which then stays as it
     * is when the archetype changes. A value the document already holds stays as it is.
     *
     * @param content    the document's content
     * @param resolution the document's resolution
     * @param slot       the slot to customize
     * @return the content with the slot's effective value as its own; the same content if there is nothing to copy
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static CharacterContent customize(@NotNull final CharacterContent content,
                                             @NotNull final Resolution resolution,
                                             @NotNull final Slot slot) {
        Objects.requireNonNull(content, "content");
        final Optional<?> effective = Objects.requireNonNull(slot, "slot")
                .of(Objects.requireNonNull(resolution, "resolution").values());
        if (slot.of(content.values()).isPresent() || effective.isEmpty()) {
            return content;
        }
        return withValues(content, slot.with(content.values(), effective));
    }

    /**
     * Gives up a document's own value, so the slot is inherited again.
     *
     * @param content the document's content
     * @param slot    the slot
     * @return the content with the slot empty and everything else as it was
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static CharacterContent reset(@NotNull final CharacterContent content, @NotNull final Slot slot) {
        Objects.requireNonNull(content, "content");
        if (Objects.requireNonNull(slot, "slot").of(content.values()).isEmpty()) {
            return content;
        }
        return withValues(content, slot.with(content.values(), Optional.empty()));
    }

    /**
     * Replaces the values of a content.
     *
     * @param content the content
     * @param values  the new values
     * @return the content with the values and everything else as it was
     */
    @NotNull
    static CharacterContent withValues(@NotNull final CharacterContent content, @NotNull final CharacterValues values) {
        return new CharacterContent(content.key(), content.formerKeys(), content.inherits(), values, content.aspects(),
                content.fields(), content.instanceLimit());
    }
}
