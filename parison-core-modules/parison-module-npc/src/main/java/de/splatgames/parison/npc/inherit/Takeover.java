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

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.document.write.Leaving;
import de.splatgames.parison.module.api.document.write.Released;
import de.splatgames.parison.module.api.document.write.RowCopy;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.PlanRef;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanBody;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.translation.api.StringRef;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Lets a character or an archetype go on without archetypes and characters that leave the project.
 *
 * <p>What the document had after inheritance is what it has afterwards. Every value, team field and inheritable aspect
 * it does not hold itself and got from a leaving archetype becomes its own, texts as copies with all translations. It
 * then inherits from the nearest archetype of its chain that stays, or from none, so whatever that one gives it keeps
 * following it. A plan that reuses a plan of a leaving document is replaced by that plan, or reuses it where it lives
 * on.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Takeover {

    /**
     * The most reuses one plan is followed through; a longer chain is kept as it is.
     */
    private static final int MAX_REUSES = 64;

    /**
     * Not instantiable.
     */
    private Takeover() {
    }

    /**
     * Returns a character's or an archetype's content without the leaving documents.
     *
     * @param content the content
     * @param leaving the documents that leave
     * @return the content with what they gave it as its own, and the texts to copy
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Released<CharacterContent> letGo(@NotNull final CharacterContent content,
                                                   @NotNull final Leaving leaving) {
        Objects.requireNonNull(content, "content");
        final Map<String, CharacterContent> ancestors = new LinkedHashMap<>();
        final Optional<ArchetypeRef> kept = walk(leaving.self().id(), content, leaving, ancestors);
        final Set<String> personal = leaving.extensions().of(NpcApi.ASPECTS).stream()
                .filter(aspect -> !aspect.extension().inheritable())
                .map(aspect -> aspect.extension().type().id()).collect(Collectors.toSet());

        CharacterValues values = content.values();
        final List<ContributedPayload> aspects = new ArrayList<>(content.aspects());
        final Map<String, JsonNode> fields = new LinkedHashMap<>(content.fields());
        final List<RowCopy> copies = new ArrayList<>();
        String scheduleFrom = null;
        for (final Map.Entry<String, CharacterContent> ancestor : ancestors.entrySet()) {
            final CharacterValues given = ancestor.getValue().values();
            for (final Slot slot : Slot.values()) {
                final Optional<?> value = slot.of(given);
                if (value.isEmpty() || slot.of(values).isPresent()) {
                    continue;
                }
                if (slot == Slot.SCHEDULE) {
                    scheduleFrom = ancestor.getKey();
                }
                values = slot.with(values, value.get() instanceof final StringRef text
                        ? Optional.of(copied(text, content.key(), slot, leaving, copies)) : value);
            }
            for (final ContributedPayload aspect : ancestor.getValue().aspects()) {
                if (!personal.contains(aspect.type().id())
                        && aspects.stream().noneMatch(own -> own.type().id().equals(aspect.type().id()))) {
                    aspects.add(aspect);
                }
            }
            ancestor.getValue().fields().forEach(fields::putIfAbsent);
        }
        values = withPlans(values, scheduleFrom, leaving);
        return new Released<>(new CharacterContent(content.key(), content.formerKeys(), kept, values, aspects, fields,
                content.instanceLimit()), copies);
    }

    /**
     * Collects the leaving archetypes at the start of a document's chain.
     *
     * @param self      the document's id
     * @param content   its content
     * @param leaving   the documents that leave
     * @param ancestors receives the archetypes by id, nearest first
     * @return the first archetype of the chain that does not leave, or empty if there is none or the chain is a loop
     */
    @NotNull
    private static Optional<ArchetypeRef> walk(@NotNull final String self,
                                               @NotNull final CharacterContent content,
                                               @NotNull final Leaving leaving,
                                               @NotNull final Map<String, CharacterContent> ancestors) {
        Optional<ArchetypeRef> next = content.inherits();
        while (next.isPresent()) {
            final String id = next.get().archetype().id();
            final Optional<CharacterContent> found = leaving.find(NpcApi.ARCHETYPE, id);
            if (found.isEmpty()) {
                return next;
            }
            if (id.equals(self) || ancestors.putIfAbsent(id, found.get()) != null) {
                return Optional.empty();
            }
            next = found.get().inherits();
        }
        return Optional.empty();
    }

    /**
     * Asks for a copy of a text.
     *
     * @param text    the text of the leaving archetype
     * @param key     the key of the document the copy is for
     * @param slot    the slot the text fills
     * @param leaving the documents that leave
     * @param copies  receives the copy
     * @return the reference to the copy
     */
    @NotNull
    private static StringRef copied(@NotNull final StringRef text,
                                    @NotNull final String key,
                                    @NotNull final Slot slot,
                                    @NotNull final Leaving leaving,
                                    @NotNull final List<RowCopy> copies) {
        final String id = StableIds.next();
        copies.add(new RowCopy(text.table(), text.entry(), id, leaving.self(), NpcApi.ID, key, slot.key()));
        return new StringRef(text.table(), id);
    }

    /**
     * Replaces the plans that reuse plans of leaving documents.
     *
     * @param values       the values with their own schedule
     * @param scheduleFrom the leaving document the schedule was taken over from, or {@code null} for none; plans of
     *                     that schedule that reuse each other now do so in the copy
     * @param leaving      the documents that leave
     * @return the values
     */
    @NotNull
    private static CharacterValues withPlans(@NotNull final CharacterValues values,
                                             @Nullable final String scheduleFrom,
                                             @NotNull final Leaving leaving) {
        final Schedule schedule = values.schedule().orElse(null);
        if (schedule == null) {
            return values;
        }
        final List<PlanSet> sets = new ArrayList<>(schedule.planSets().size());
        for (final PlanSet set : schedule.planSets()) {
            final List<Plan> plans = set.plans().stream().map(plan -> new Plan(plan.id(), plan.name(), plan.when(),
                    body(plan.body(), scheduleFrom, leaving))).toList();
            sets.add(new PlanSet(set.id(), set.name(), set.when(), plans, set.onNoPlan()));
        }
        final Schedule replaced = new Schedule(sets);
        return replaced.equals(schedule) ? values
                : Slot.SCHEDULE.with(values, Optional.of(replaced));
    }

    /**
     * Follows a plan's reuses out of the leaving documents.
     *
     * @param body         the plan's body
     * @param scheduleFrom the leaving document the schedule was taken over from, or {@code null}
     * @param leaving      the documents that leave
     * @return the body to keep; {@code body} itself if it reuses nothing that leaves, or a plan that does not exist
     */
    @NotNull
    private static PlanBody body(@NotNull final PlanBody body,
                                 @Nullable final String scheduleFrom,
                                 @NotNull final Leaving leaving) {
        final Set<String> seen = new HashSet<>();
        PlanBody current = body;
        while (current instanceof PlanBody.Reuse(final PlanRef ref) && leaving.leaves(ref.character().id())) {
            if (seen.size() >= MAX_REUSES || !seen.add(ref.target())) {
                return body;
            }
            final Source source = source(ref.character().id(), leaving);
            if (source == null) {
                return body;
            }
            if (source.schedule() == null) {
                return new PlanBody.Reuse(new PlanRef(source.document().archetype(), ref.plan()));
            }
            if (source.document().archetype().id().equals(scheduleFrom)) {
                return new PlanBody.Reuse(new PlanRef(leaving.self(), ref.plan()));
            }
            final Optional<Plan> found = source.schedule().planSets().stream().flatMap(set -> set.plans().stream())
                    .filter(plan -> plan.id().equals(ref.plan())).findFirst();
            if (found.isEmpty()) {
                return body;
            }
            current = found.get().body();
        }
        return current;
    }

    /**
     * Finds where a leaving document has its schedule from.
     *
     * @param document the document's id
     * @param leaving  the documents that leave
     * @return the document that holds the schedule, with the schedule if it leaves; or {@code null} if none does
     */
    @Nullable
    private static Source source(@NotNull final String document, @NotNull final Leaving leaving) {
        final CharacterContent content = leaving.find(NpcApi.ARCHETYPE, document)
                .or(() -> leaving.find(NpcApi.CHARACTER, document)).orElse(null);
        if (content == null) {
            return null;
        }
        if (content.values().schedule().isPresent()) {
            return new Source(ArchetypeRef.of(document), content.values().schedule().get());
        }
        final Map<String, CharacterContent> ancestors = new LinkedHashMap<>();
        final Optional<ArchetypeRef> staying = walk(document, content, leaving, ancestors);
        for (final Map.Entry<String, CharacterContent> ancestor : ancestors.entrySet()) {
            if (ancestor.getValue().values().schedule().isPresent()) {
                return new Source(ArchetypeRef.of(ancestor.getKey()), ancestor.getValue().values().schedule().get());
            }
        }
        return staying.map(reference -> new Source(reference, null)).orElse(null);
    }

    /**
     * The document a schedule comes from.
     *
     * @param document the document
     * @param schedule its schedule, or {@code null} if it stays, with whatever schedule it has
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Source(@NotNull ArchetypeRef document, @Nullable Schedule schedule) {
    }
}
