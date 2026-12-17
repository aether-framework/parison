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


package de.splatgames.parison.npc.agent;

import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.agent.ChangeCharacter;
import de.splatgames.parison.npc.api.agent.ChangedCharacter;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.ExportKeys;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.inherit.Resolution;
import de.splatgames.parison.npc.inherit.Slot;
import de.splatgames.parison.npc.integration.translation.CharacterTextActions;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionIssue;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Changes values, texts, the export key or the archetype of one character or archetype.
 *
 * <p>The tool checks the whole call before it writes anything: every change must name the own value it replaces as
 * read, every new value must be one the character can hold, and a call that fails one check writes nothing. Its
 * edits touch only the document itself, never an archetype: changing an inherited value gives the document its own
 * value, and the result says so. Parison applies the edits with the same guards as a person's save, so a change a
 * person could not save, such as an archetype that would inherit from itself, is refused all the same.
 *
 * <p>The name and the description are texts in Translation rows that belong to the character. They are written by the
 * Characters module's own text action, which needs a call that can run actions; where the call cannot, the change is
 * refused with a pointer to where the text can be changed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterChangeTool implements ToolProvider<ChangeCharacter, ChangedCharacter> {

    /**
     * Creates the tool.
     */
    CharacterChangeTool() {
    }

    /**
     * Checks and makes the changes.
     *
     * @param call the call
     * @return one sentence per change
     * @throws ToolFailure if the document is not one the caller may change, or a change cannot be made; nothing is
     *                     written then
     */
    @NotNull
    @Override
    public ToolResult<ChangedCharacter> call(@NotNull final ToolCall<ChangeCharacter> call) throws ToolFailure {
        final ChangeCharacter input = call.input();
        final ProjectDocuments documents = call.documents();
        final ProjectDocument<CharacterContent> target = AgentDocuments.find(documents, input.id())
                .orElseThrow(() -> new ToolFailure("Nothing was written: there is no character or archetype "
                        + input.id() + " you may change; list them with npc__characters_read"));
        final CharacterContent before = target.content();
        final Archetypes archetypes = Archetypes.of(documents);
        final Resolution resolved = Inheritance.resolve(target.id(), before, archetypes);
        final List<String> wrong = new ArrayList<>();
        final List<String> changes = new ArrayList<>();
        CharacterContent after = this.key(before, input, target, documents, wrong, changes);
        after = archetype(after, input, documents, wrong, changes);
        final ObjectNode json = (ObjectNode) AgentDocuments.encode(after);
        final Set<Slot> changed = values(json, before, input, wrong);
        texts(call, target, before, resolved, input, wrong);
        conditions(call, before, json, changed, wrong);
        if (!wrong.isEmpty()) {
            throw new ToolFailure("Nothing was written: " + String.join("; ", wrong));
        }
        final CharacterContent result = Objects.requireNonNull(AgentDocuments.decode(json, new ArrayList<>()));
        final Resolution resolvedAfter = Inheritance.resolve(target.id(), result, archetypes);
        edits(call, target, AgentDocuments.encode(before), AgentDocuments.encode(result));
        for (final Slot slot : changed) {
            changes.add(sentence(slot, before, result, resolved, resolvedAfter, target, documents));
        }
        this.writeTexts(call, target, before, resolved, input, documents, changes);
        if (changes.isEmpty()) {
            changes.add("Nothing was changed: the call asked for no change.");
        }
        return ToolResult.of(new ChangedCharacter(target.id(), changes), call.edits());
    }

    /**
     * Gives the document a new export key; the old one stays a former key.
     *
     * @param content   the content so far
     * @param input     the input
     * @param target    the document
     * @param documents the documents the caller sees
     * @param wrong     receives what cannot be changed
     * @param changes   receives the sentence of the change
     * @return the content with the key
     */
    @NotNull
    private CharacterContent key(@NotNull final CharacterContent content, @NotNull final ChangeCharacter input,
                                 @NotNull final ProjectDocument<CharacterContent> target,
                                 @NotNull final ProjectDocuments documents, @NotNull final List<String> wrong,
                                 @NotNull final List<String> changes) {
        if (input.key().isEmpty() || input.key().get().equals(content.key())) {
            return content;
        }
        final String key = input.key().get();
        for (final ProjectDocument<CharacterContent> other : AgentDocuments.all(documents)) {
            if (!other.id().equals(target.id()) && ExportKeys.held(other.content()).contains(key)) {
                wrong.add("the export key " + key + " is held by \"" + other.name() + "\"");
                return content;
            }
        }
        try {
            final CharacterContent renamed = ExportKeys.rename(content, key);
            changes.add("The export key is now " + key + "; games still find it by its former key "
                    + content.key() + ".");
            return renamed;
        } catch (final IllegalArgumentException invalid) {
            wrong.add("the export key " + key + " is not valid: " + invalid.getMessage());
            return content;
        }
    }

    /**
     * Lets the document inherit from another archetype, or from none.
     *
     * @param content   the content so far
     * @param input     the input
     * @param documents the documents the caller sees
     * @param wrong     receives what cannot be changed
     * @param changes   receives the sentence of the change
     * @return the content with the archetype
     */
    @NotNull
    private static CharacterContent archetype(@NotNull final CharacterContent content,
                                              @NotNull final ChangeCharacter input,
                                              @NotNull final ProjectDocuments documents,
                                              @NotNull final List<String> wrong,
                                              @NotNull final List<String> changes) {
        if (input.archetype().isEmpty()) {
            return content;
        }
        final String id = input.archetype().get();
        final Optional<ArchetypeRef> inherits;
        if (id.isEmpty()) {
            inherits = Optional.empty();
        } else if (documents.documents(NpcApi.ARCHETYPE).stream().anyMatch(found -> found.id().equals(id))) {
            inherits = Optional.of(ArchetypeRef.of(id));
        } else {
            wrong.add("there is no archetype " + id + " you may read");
            return content;
        }
        if (inherits.equals(content.inherits())) {
            return content;
        }
        changes.add(inherits.map(reference -> "It now inherits from the archetype "
                + AgentDocuments.named(documents, id) + ".").orElse("It no longer inherits from an archetype."));
        return new CharacterContent(content.key(), content.formerKeys(), inherits, content.values(),
                content.aspects(), content.fields(), content.instanceLimit());
    }

    /**
     * Applies the value changes to the stored JSON, checking each against what it replaces and what a character can
     * hold.
     *
     * @param json   the stored JSON so far; changed in place
     * @param before the content as stored
     * @param input  the input
     * @param wrong  receives what cannot be changed
     * @return the slots changed, in the input's order
     * @throws ToolFailure if a text sent is no JSON
     */
    @NotNull
    private static Set<Slot> values(@NotNull final ObjectNode json, @NotNull final CharacterContent before,
                                    @NotNull final ChangeCharacter input, @NotNull final List<String> wrong)
            throws ToolFailure {
        final Set<Slot> changed = new LinkedHashSet<>();
        final Set<Slot> seen = EnumSet.noneOf(Slot.class);
        for (final ChangeCharacter.ValueChange change : input.values()) {
            final Optional<Slot> found = AgentDocuments.slot(change.slot());
            if (found.isEmpty() || AgentDocuments.text(found.get())) {
                wrong.add(found.isEmpty() ? "there is no slot " + change.slot() + "; the slots are role, homes, "
                        + "appearance, portraits, schedule, relations, social and walkSpeed"
                        : "the " + change.slot() + " is a text; change it under texts");
                continue;
            }
            final Slot slot = found.get();
            if (!seen.add(slot)) {
                wrong.add("the " + slot.key() + " is changed twice");
                continue;
            }
            final Optional<JsonNode> own = AgentDocuments.value(before, slot);
            final Optional<JsonNode> replaces = change.replaces().isPresent()
                    ? Optional.of(AgentDocuments.parse(change.replaces().get(), "replaces of " + slot.key()))
                    : Optional.empty();
            if (!same(own, replaces)) {
                wrong.add("the " + slot.key() + (own.isPresent() ? " has its own value " + own.get()
                        : " has no own value") + ", not the one you replace; read it again with npc__characters_read");
                continue;
            }
            final ObjectNode values = values(json);
            final JsonNode previous = values.get(slot.key());
            if (change.value().isPresent()) {
                values.set(slot.key(), AgentDocuments.parse(change.value().get(), "the value of " + slot.key()));
            } else {
                values.remove(slot.key());
            }
            final List<String> why = new ArrayList<>();
            if (AgentDocuments.decode(json, why) == null) {
                wrong.add("the value of " + slot.key() + " is not valid: " + String.join(", ", why));
                if (previous == null) {
                    values.remove(slot.key());
                } else {
                    values.set(slot.key(), previous);
                }
                continue;
            }
            changed.add(slot);
        }
        return changed;
    }

    /**
     * Checks every condition a schedule change adds or changes: each test must be one an active module provides,
     * with the values it requires. A condition the call leaves as it was is not checked, so a test of a module that
     * is gone never blocks a change elsewhere. Without the World there is nothing to check against.
     *
     * @param call    the call
     * @param before  the content as stored
     * @param json    the stored JSON with the changes
     * @param changed the slots the call changes
     * @param wrong   receives what is wrong with a condition
     */
    private static void conditions(@NotNull final ToolCall<ChangeCharacter> call,
                                   @NotNull final CharacterContent before, @NotNull final ObjectNode json,
                                   @NotNull final Set<Slot> changed, @NotNull final List<String> wrong) {
        final Optional<World> world = call.services().find(WorldApi.WORLD_SERVICE);
        if (!changed.contains(Slot.SCHEDULE) || world.isEmpty()) {
            return;
        }
        final CharacterContent after = AgentDocuments.decode(json, new ArrayList<>());
        if (after == null || after.values().schedule().isEmpty()) {
            return;
        }
        final Set<Condition> kept = new HashSet<>();
        before.values().schedule().ifPresent(schedule -> schedule.planSets().forEach(set -> {
            kept.add(set.when());
            set.plans().forEach(plan -> kept.add(plan.when()));
        }));
        for (final PlanSet set : after.values().schedule().get().planSets()) {
            condition(world.get(), "the plan set \"" + set.name() + "\"", set.when(), kept, wrong);
            for (final Plan plan : set.plans()) {
                condition(world.get(), "the plan \"" + plan.name() + "\" of the plan set \"" + set.name() + "\"",
                        plan.when(), kept, wrong);
            }
        }
    }

    /**
     * Checks one condition the call adds or changes.
     *
     * @param world the world
     * @param where what the condition belongs to, in words
     * @param when  the condition
     * @param kept  the conditions as stored, which are not checked
     * @param wrong receives what is wrong with it
     */
    private static void condition(@NotNull final World world, @NotNull final String where,
                                  @NotNull final Condition when, @NotNull final Set<Condition> kept,
                                  @NotNull final List<String> wrong) {
        if (kept.contains(when)) {
            return;
        }
        for (final ConditionIssue issue : world.check(when)) {
            wrong.add("the condition of " + where + (issue.path().isEmpty() ? "" : " at " + issue.path())
                    + " is not valid: " + issue.message() + " (world__state_read lists every test with the values "
                    + "it takes)");
        }
    }

    /**
     * Returns the values object of stored JSON, adding it when missing.
     *
     * @param json the stored JSON
     * @return the values object
     */
    @NotNull
    private static ObjectNode values(@NotNull final ObjectNode json) {
        final JsonNode values = json.get("values");
        return values instanceof ObjectNode object ? object : json.putObject("values");
    }

    /**
     * Tells whether two values are the same, numbers compared by their value.
     *
     * @param left  one value
     * @param right the other
     * @return whether both are absent or both equal
     */
    static boolean same(@NotNull final Optional<JsonNode> left, @NotNull final Optional<JsonNode> right) {
        if (left.isEmpty() || right.isEmpty()) {
            return left.isEmpty() && right.isEmpty();
        }
        return left.get().equals((first, second) -> first.equals(second) || (first.isNumber() && second.isNumber()
                && first.decimalValue().compareTo(second.decimalValue()) == 0) ? 0 : 1, right.get());
    }

    /**
     * Checks the text changes.
     *
     * @param call     the call
     * @param target   the document
     * @param before   the content as stored
     * @param resolved the resolved values as stored
     * @param input    the input
     * @param wrong    receives what cannot be changed
     */
    private static void texts(@NotNull final ToolCall<ChangeCharacter> call,
                              @NotNull final ProjectDocument<CharacterContent> target,
                              @NotNull final CharacterContent before, @NotNull final Resolution resolved,
                              @NotNull final ChangeCharacter input, @NotNull final List<String> wrong) {
        final Set<Slot> seen = EnumSet.noneOf(Slot.class);
        for (final ChangeCharacter.TextChange change : input.texts()) {
            final Optional<Slot> slot = AgentDocuments.slot(change.slot()).filter(AgentDocuments::text);
            if (slot.isEmpty()) {
                wrong.add("there is no text " + change.slot() + "; the texts are name and description");
                continue;
            }
            if (!seen.add(slot.get())) {
                wrong.add("the " + change.slot() + " is changed twice");
                continue;
            }
            if (!target.type().equals(NpcApi.CHARACTER)) {
                wrong.add("an archetype's " + change.slot() + " is set by a person in the archetype editor");
            } else if (!(call instanceof ActionCall<?>)) {
                wrong.add(pointer(slot.get(), before, resolved));
            }
        }
    }

    /**
     * Says where a text can be changed when this call cannot write it.
     *
     * @param slot     the text's slot
     * @param before   the content as stored
     * @param resolved the resolved values as stored
     * @return the sentence
     */
    @NotNull
    private static String pointer(@NotNull final Slot slot, @NotNull final CharacterContent before,
                                  @NotNull final Resolution resolved) {
        final Optional<StringRef> own = slot.of(before.values()).map(StringRef.class::cast);
        if (own.isPresent()) {
            return "the " + slot.key() + " lives in its own Translation row " + own.get().entry() + " of the table "
                    + own.get().table().id() + "; change its text there with translation__translations_change in "
                    + "the table's source language";
        }
        return "the " + slot.key() + (slot.of(resolved.values()).isPresent() ? " is inherited" : " is not set")
                + " and the character has no own text for it yet; a person gives it one in the character editor";
    }

    /**
     * Writes the text changes through the module's own text action.
     *
     * @param call      the call
     * @param target    the document
     * @param before    the content as stored
     * @param resolved  the resolved values as stored
     * @param input     the input
     * @param documents the documents the caller sees
     * @param changes   receives one sentence per text
     * @throws ToolFailure if Translation refuses a text; nothing is written then
     */
    private void writeTexts(@NotNull final ToolCall<ChangeCharacter> call,
                            @NotNull final ProjectDocument<CharacterContent> target,
                            @NotNull final CharacterContent before, @NotNull final Resolution resolved,
                            @NotNull final ChangeCharacter input, @NotNull final ProjectDocuments documents,
                            @NotNull final List<String> changes) throws ToolFailure {
        if (input.texts().isEmpty() || !(call instanceof ActionCall<?> actions)) {
            return;
        }
        for (final ChangeCharacter.TextChange change : input.texts()) {
            final Slot slot = AgentDocuments.slot(change.slot()).orElseThrow();
            try {
                actions.actions().run(CharacterTextActions.WRITE, new CharacterTextActions.WriteText(target.id(),
                        slot.key(), change.text(), change.replaces()));
            } catch (final ActionFailure refused) {
                throw new ToolFailure("Nothing was written: " + refused.getMessage());
            }
            final String from = CharactersReadTool.from(before, resolved, slot);
            changes.add(switch (from) {
                case "own" -> "The " + slot.key() + " text changed.";
                case "inherited" -> "The " + slot.key() + " was inherited from the archetype "
                        + AgentDocuments.named(documents, resolved.valueFrom().get(slot)) + "; the character now has"
                        + " its own text, and the archetype's text is unchanged.";
                default -> "The " + slot.key() + " text is set.";
            });
        }
    }

    /**
     * Emits one edit per stored property that changed; the values one per slot.
     *
     * <p>A value given up is not removed on its own, which would be a deletion the tool may not make: the values are
     * then replaced as a whole against the values as stored, which still refuses a concurrent change of any of them.
     *
     * @param call   the call
     * @param target the document
     * @param before the stored JSON now
     * @param after  the stored JSON after the change
     */
    private static void edits(@NotNull final ToolCall<ChangeCharacter> call,
                              @NotNull final ProjectDocument<CharacterContent> target,
                              @NotNull final JsonNode before, @NotNull final JsonNode after) {
        final DocumentRef document = DocumentRef.of(target.id());
        final Set<String> names = new LinkedHashSet<>(before.propertyNames());
        names.addAll(after.propertyNames());
        for (final String name : names) {
            final JsonNode old = before.get(name);
            final JsonNode now = after.get(name);
            if (name.equals("values") && old != null && now != null && now.propertyNames().containsAll(
                    old.propertyNames())) {
                final Set<String> slots = new LinkedHashSet<>(old.propertyNames());
                slots.addAll(now.propertyNames());
                for (final String slot : slots) {
                    set(call, document, DocumentPath.ROOT.property(name).property(slot), old.get(slot),
                            now.get(slot));
                }
            } else {
                set(call, document, DocumentPath.ROOT.property(name), old, now);
            }
        }
    }

    /**
     * Emits one edit when a value differs.
     *
     * @param call     the call
     * @param document the document
     * @param path     the path
     * @param old      the value now, or {@code null}
     * @param now      the value after, or {@code null}
     */
    private static void set(@NotNull final ToolCall<ChangeCharacter> call, @NotNull final DocumentRef document,
                            @NotNull final DocumentPath path, @Nullable final JsonNode old,
                            @Nullable final JsonNode now) {
        if (!Objects.equals(old, now)) {
            call.edits().set(document, path, old, now);
        }
    }

    /**
     * Says what a value change did, in words.
     *
     * @param slot          the slot
     * @param before        the content as stored
     * @param after         the content after the change
     * @param resolved      the resolved values as stored
     * @param resolvedAfter the resolved values after the change
     * @param target        the document
     * @param documents     the documents the caller sees
     * @return the sentence
     */
    @NotNull
    private static String sentence(@NotNull final Slot slot, @NotNull final CharacterContent before,
                                   @NotNull final CharacterContent after, @NotNull final Resolution resolved,
                                   @NotNull final Resolution resolvedAfter,
                                   @NotNull final ProjectDocument<CharacterContent> target,
                                   @NotNull final ProjectDocuments documents) {
        final String what = target.type().equals(NpcApi.ARCHETYPE) ? "the archetype" : "the character";
        final String from = CharactersReadTool.from(before, resolved, slot);
        if (slot.of(after.values()).isPresent()) {
            return switch (from) {
                case "own" -> "The " + slot.key() + " changed.";
                case "inherited" -> "The " + slot.key() + " was inherited from the archetype "
                        + AgentDocuments.named(documents, resolved.valueFrom().get(slot)) + "; " + what
                        + " now has its own value, and the archetype is unchanged.";
                default -> "The " + slot.key() + " is set.";
            };
        }
        if (!from.equals("own")) {
            return "The " + slot.key() + " had no own value; nothing was given up.";
        }
        if (slot.of(resolvedAfter.values()).isPresent()) {
            return "The " + slot.key() + " is no longer " + what + "'s own; it follows the archetype "
                    + AgentDocuments.named(documents, resolvedAfter.valueFrom().get(slot)) + " again.";
        }
        return "The " + slot.key() + " is no longer set; no archetype gives it a value.";
    }

    /**
     * Names the type for tests and logs.
     *
     * @return the class name
     */
    @NotNull
    @Override
    public String toString() {
        return "CharacterChangeTool";
    }
}
