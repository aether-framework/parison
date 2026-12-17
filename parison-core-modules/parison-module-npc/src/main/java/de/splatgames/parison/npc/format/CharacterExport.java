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

package de.splatgames.parison.npc.format;

import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.npc.api.Characters;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Composition;
import de.splatgames.parison.npc.api.appearance.Layer;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.cast.Activity;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.cast.RelationType;
import de.splatgames.parison.npc.api.cast.Role;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import de.splatgames.parison.npc.api.export.ExportedCredit;
import de.splatgames.parison.npc.api.export.ExportedPlan;
import de.splatgames.parison.npc.api.export.ExportedPlanSet;
import de.splatgames.parison.npc.api.export.ExportedPortrait;
import de.splatgames.parison.npc.api.export.ExportedRef;
import de.splatgames.parison.npc.api.export.ExportedRelation;
import de.splatgames.parison.npc.api.export.ExportedSheet;
import de.splatgames.parison.npc.api.export.ExportedStop;
import de.splatgames.parison.npc.api.export.ExportedText;
import de.splatgames.parison.npc.api.expression.Expression;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.relation.Relation;
import de.splatgames.parison.npc.api.relation.Relations;
import de.splatgames.parison.npc.api.relation.Tie;
import de.splatgames.parison.npc.api.rig.Part;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.schedule.Plan;
import de.splatgames.parison.npc.api.schedule.PlanSet;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.inherit.Resolution;
import de.splatgames.parison.npc.schedule.PlanReuse;
import de.splatgames.parison.npc.service.CharacterService;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Maps a character to its export view, {@link ExportedCharacter}.
 *
 * <p>The view is the character as the project resolves it, never a second reading of the stored content: its values
 * are those {@link CharacterService} gives every module, its aspects and team fields those inheritance resolves for
 * the same character. On top it names what the content holds only by id: archetypes, characters, expressions,
 * activities and relation kinds carry their export key and display name, texts their translation key and texts, and
 * the plans that reuse others carry the stops they lead to.
 *
 * <p>What the export leaves out is decided here as well: team fields only reach the view when the cast marks them as
 * included in exports, aspects only when their module is installed, relations and social details only when the cast
 * has them switched on.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterExport {

    /**
     * Who the character service is opened for; the export reads with no person's rights of its own.
     */
    private static final ServiceCaller CALLER = new ServiceCaller("export", NpcApi.ID);

    /**
     * The range of the translation service the view reads texts from.
     */
    private static final String STRINGS_RANGE = "^1.0";

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private CharacterExport() {
    }

    /**
     * Maps a character to its export view.
     *
     * <p>The context's project must hold the project's characters, archetypes, cast and rigs; a document not among
     * them is mapped as if it were, with its own content.
     *
     * @param document the character
     * @param context  the export's project, services, contributions and files; valid only during the export
     * @return the view; its {@link ExportedCharacter#sheet()} reads the context's files when it is baked, so it is
     *         used only during the same export
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ExportedCharacter map(@NotNull final ProjectDocument<CharacterContent> document,
                                        @NotNull final FormatContext context) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(context, "context");
        final ProjectDocuments project = context.project();
        final Names names = Names.of(project, document);
        final CharacterContent content = document.content();
        final CastContent cast = CharacterService.cast(project);
        final Archetypes archetypes = Archetypes.of(project);
        final Resolution resolution = Inheritance.resolve(document.id(), content, archetypes, inheritable(context));
        final Characters characters = CharacterService.open(ServiceCall.of("export", CALLER, project));
        final CharacterRef self = new CharacterRef(DocumentRef.of(document.id()));
        final CharacterValues values = characters.resolved(self)
                .orElseGet(() -> CharacterService.switched(resolution.values(), cast));
        final Optional<TranslationStrings> strings = strings(context);
        final Map<String, RigContent> rigs = new HashMap<>();
        for (final ProjectDocument<RigContent> rig : project.documents(NpcApi.RIG)) {
            rigs.putIfAbsent(rig.id(), rig.content());
        }
        final Function<RigRef, Optional<RigContent>> rigOf = ref -> Optional.ofNullable(rigs.get(ref.rig().id()));
        final Function<AssetRef, Optional<BufferedImage>> images = ref -> Images.image(context, ref);
        return new ExportedCharacter(document.id(), content.key(), content.formerKeys(), document.name(),
                content.inherits().map(ref -> names.ref(ref.archetype().id())),
                values.name().map(ref -> text(ref, strings)),
                values.description().map(ref -> text(ref, strings)),
                values.role(),
                values.role().flatMap(role -> cast.roles().stream().filter(each -> each.key().equals(role))
                        .map(Role::name).findFirst()),
                values.homes().orElse(List.of()),
                values.appearance(),
                values.appearance().map(appearance -> ExportedSheet.of(appearance, rigOf, images))
                        .orElse(ExportedSheet.none()),
                portraits(values.portraits().orElse(Map.of()), cast),
                schedule(document, values.schedule().orElse(Schedule.EMPTY), project, archetypes, cast),
                relations(self, values, project, characters, cast, names),
                values.social(),
                values.walkSpeed(),
                fields(resolution.fields(), cast),
                aspects(resolution.aspects(), context),
                credits(values.appearance(), rigOf, names));
    }

    /**
     * Finds the translation service, if the Translation module is installed.
     *
     * @param context the export's context
     * @return the service, or empty
     */
    @NotNull
    private static Optional<TranslationStrings> strings(@NotNull final FormatContext context) {
        try {
            return context.services().find(TranslationApi.STRINGS, STRINGS_RANGE);
        } catch (final RuntimeException failure) {
            return Optional.empty();
        }
    }

    /**
     * Names a translated text.
     *
     * @param ref     the text
     * @param strings the translation service, if installed
     * @return the text with its key and texts as far as the project knows them
     */
    @NotNull
    private static ExportedText text(@NotNull final StringRef ref,
                                     @NotNull final Optional<TranslationStrings> strings) {
        Optional<StringInfo> info;
        try {
            info = strings.flatMap(service -> service.string(ref.table().id(), ref.entry()));
        } catch (final RuntimeException failure) {
            info = Optional.empty();
        }
        final Map<String, String> texts = new TreeMap<>();
        info.ifPresent(found -> found.source().ifPresent(source -> texts.put(found.sourceLocale(), source)));
        return new ExportedText(ref.table().id(), ref.entry(), info.map(StringInfo::key),
                info.map(StringInfo::sourceLocale), texts,
                info.map(found -> new TreeMap<>(found.status())).orElse(new TreeMap<>()));
    }

    /**
     * Lists the portraits in the order of the cast's expressions; portraits of expressions the cast no longer has
     * follow, by id.
     *
     * @param portraits the portraits by expression id
     * @param cast      the cast
     * @return the portraits
     */
    @NotNull
    private static List<ExportedPortrait> portraits(@NotNull final Map<String, AssetRef> portraits,
                                                    @NotNull final CastContent cast) {
        final List<ExportedPortrait> listed = new ArrayList<>();
        final Set<String> named = new HashSet<>();
        for (final Expression expression : cast.expressions()) {
            final AssetRef image = portraits.get(expression.id());
            if (image != null && named.add(expression.id())) {
                listed.add(new ExportedPortrait(new ExportedRef(expression.id(), Optional.of(expression.key()),
                        Optional.of(expression.name())), image));
            }
        }
        new TreeMap<>(portraits).forEach((id, image) -> {
            if (!named.contains(id)) {
                listed.add(new ExportedPortrait(new ExportedRef(id, Optional.empty(), Optional.empty()), image));
            }
        });
        return listed;
    }

    /**
     * Resolves the schedule: every plan with the stops it leads to, through the plans it reuses.
     *
     * @param document   the character
     * @param schedule   its resolved schedule
     * @param project    the project
     * @param archetypes the project's archetypes
     * @param cast       the cast, which names the activities
     * @return the plan sets
     */
    @NotNull
    private static List<ExportedPlanSet> schedule(@NotNull final ProjectDocument<CharacterContent> document,
                                                  @NotNull final Schedule schedule,
                                                  @NotNull final ProjectDocuments project,
                                                  @NotNull final Archetypes archetypes,
                                                  @NotNull final CastContent cast) {
        if (schedule.planSets().isEmpty()) {
            return List.of();
        }
        final Map<String, CharacterContent> contents = new HashMap<>();
        for (final ProjectDocument<CharacterContent> each : project.documents(NpcApi.CHARACTER)) {
            contents.putIfAbsent(each.id(), each.content());
        }
        for (final ProjectDocument<CharacterContent> each : project.documents(NpcApi.ARCHETYPE)) {
            contents.putIfAbsent(each.id(), each.content());
        }
        contents.putIfAbsent(document.id(), document.content());
        final Map<String, Optional<Schedule>> resolved = new HashMap<>();
        final Function<String, Optional<Schedule>> schedules = id -> resolved.computeIfAbsent(id,
                key -> Optional.ofNullable(contents.get(key)).map(content -> Inheritance.resolve(key, content,
                        archetypes).values().schedule().orElse(Schedule.EMPTY)));
        final List<ExportedPlanSet> sets = new ArrayList<>();
        for (final PlanSet set : schedule.planSets()) {
            final List<ExportedPlan> plans = new ArrayList<>();
            for (final Plan plan : set.plans()) {
                final PlanReuse.Expansion expansion = PlanReuse.expand(document.id(), plan, schedules);
                final List<ExportedStop> stops = new ArrayList<>();
                for (final Stop stop : expansion.stops()) {
                    stops.add(new ExportedStop(stop.id(), stop.at(), stop.time(), stop.facing(),
                            stop.activity().map(activity -> activity(activity, cast))));
                }
                plans.add(new ExportedPlan(plan.id(), plan.name(), plan.when(), stops, expansion.reused(),
                        expansion.failure()));
            }
            sets.add(new ExportedPlanSet(set.id(), set.name(), set.when(), plans, set.onNoPlan()));
        }
        return sets;
    }

    /**
     * Names an activity by the cast.
     *
     * @param activity the activity
     * @param cast     the cast
     * @return the activity with its key and name, or with its id alone if the cast no longer has it
     */
    @NotNull
    private static ExportedRef activity(@NotNull final ActivityRef activity, @NotNull final CastContent cast) {
        for (final Activity each : cast.activities()) {
            if (each.id().equals(activity.activity())) {
                return new ExportedRef(each.id(), Optional.of(each.key()), Optional.of(each.name()));
            }
        }
        return new ExportedRef(activity.activity(), Optional.empty(), Optional.empty());
    }

    /**
     * Reads every tie of the character from its side: the relations it states, then those others state about it.
     *
     * @param self       the character
     * @param values     its resolved values
     * @param project    the project
     * @param characters the character service, which resolves the others
     * @param cast       the cast
     * @param names      the names of the project's characters
     * @return the relations; empty when the cast has relations switched off
     */
    @NotNull
    private static List<ExportedRelation> relations(@NotNull final CharacterRef self,
                                                    @NotNull final CharacterValues values,
                                                    @NotNull final ProjectDocuments project,
                                                    @NotNull final Characters characters,
                                                    @NotNull final CastContent cast,
                                                    @NotNull final Names names) {
        if (!cast.relations()) {
            return List.of();
        }
        final Map<CharacterRef, List<Relation>> stated = new LinkedHashMap<>();
        stated.put(self, values.relations().orElse(List.of()));
        for (final ProjectDocument<CharacterContent> other : project.documents(NpcApi.CHARACTER)) {
            final CharacterRef ref = new CharacterRef(DocumentRef.of(other.id()));
            if (!stated.containsKey(ref)) {
                stated.put(ref, characters.resolved(ref).flatMap(CharacterValues::relations).orElse(List.of()));
            }
        }
        final List<ExportedRelation> relations = new ArrayList<>();
        for (final Tie tie : Relations.of(self, stated, cast)) {
            final String note = stated.getOrDefault(tie.holder(), List.of()).stream()
                    .filter(relation -> relation.id().equals(tie.relation())).map(Relation::note).findFirst()
                    .orElse("");
            final Optional<String> kindName = cast.relationTypes().stream()
                    .filter(type -> type.key().equals(tie.kind())).map(RelationType::name).findFirst();
            relations.add(new ExportedRelation(names.ref(tie.other().character().id()), tie.kind(), kindName,
                    tie.relation(), tie.stated(), note));
        }
        return relations;
    }

    /**
     * Keeps the team fields the cast marks as included in exports.
     *
     * @param fields the resolved fields
     * @param cast   the cast
     * @return the fields that leave the project, in their resolved order
     */
    @NotNull
    private static Map<String, JsonNode> fields(@NotNull final Map<String, JsonNode> fields,
                                                @NotNull final CastContent cast) {
        final Set<String> included = new HashSet<>();
        for (final Field field : cast.fields().resolved()) {
            if (field.includedInExport()) {
                included.add(field.id());
            }
        }
        final Map<String, JsonNode> kept = new LinkedHashMap<>();
        fields.forEach((id, value) -> {
            if (included.contains(id)) {
                kept.put(id, value);
            }
        });
        return kept;
    }

    /**
     * Keeps the aspects whose module is installed.
     *
     * @param aspects the resolved aspects
     * @param context the export's context, which lists the installed aspects
     * @return the aspects of installed modules
     */
    @NotNull
    private static List<ContributedPayload> aspects(@NotNull final List<ContributedPayload> aspects,
                                                    @NotNull final FormatContext context) {
        final Set<PayloadType> present = new HashSet<>();
        for (final Contributed<CharacterAspect> aspect : context.extensions().of(NpcApi.ASPECTS)) {
            present.add(aspect.extension().type());
        }
        return aspects.stream().filter(aspect -> present.contains(aspect.type())).toList();
    }

    /**
     * Returns the aspect inheritance rule of the installed modules: an aspect type its module declares not inheritable
     * comes only from the character itself; every other type, a type of an absent module included, is inherited.
     *
     * @param context the export's context
     * @return says by payload type id whether an archetype passes the aspect on
     */
    @NotNull
    static Predicate<String> inheritable(@NotNull final FormatContext context) {
        final Set<String> notInherited = new HashSet<>();
        for (final Contributed<CharacterAspect> aspect : context.extensions().of(NpcApi.ASPECTS)) {
            if (!aspect.extension().inheritable()) {
                notInherited.add(aspect.extension().type().id());
            }
        }
        return type -> !notInherited.contains(type);
    }

    /**
     * Lists the license and credits of every rig part the look and its variants draw, each part once.
     *
     * @param appearance the look, if any
     * @param rigs       finds a rig's content
     * @param names      the names of the project's documents
     * @return the credits, in the order the looks draw the parts
     */
    @NotNull
    private static List<ExportedCredit> credits(@NotNull final Optional<Appearance> appearance,
                                                @NotNull final Function<RigRef, Optional<RigContent>> rigs,
                                                @NotNull final Names names) {
        if (appearance.isEmpty()) {
            return List.of();
        }
        final List<Look> looks = new ArrayList<>();
        looks.add(appearance.get().look());
        for (final Variant variant : appearance.get().variants()) {
            looks.add(Composition.effective(appearance.get().look(), variant.look()));
        }
        final Set<String> seen = new HashSet<>();
        final List<ExportedCredit> credits = new ArrayList<>();
        for (final Look look : looks) {
            final Optional<RigContent> rig = rigs.apply(look.rig());
            if (rig.isEmpty()) {
                continue;
            }
            final String rigId = look.rig().rig().id();
            for (final Layer layer : Composition.layers(rig.get(), look)) {
                final Optional<Part> part = layer.part().flatMap(rig.get()::part);
                if (part.isPresent() && seen.add(rigId + "\n" + part.get().id())) {
                    credits.add(new ExportedCredit(names.ref(rigId), part.get().id(), part.get().name(),
                            part.get().license(), part.get().credits()));
                }
            }
        }
        return credits;
    }

    /**
     * The export keys and names of the project's documents.
     *
     * @param keys  the export key by document id, for characters and archetypes
     * @param names the document name by id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Names(@NotNull Map<String, String> keys, @NotNull Map<String, String> names) {

        /**
         * Collects the keys and names of the project's characters, archetypes and rigs.
         *
         * @param project  the project
         * @param document the character being mapped, which may not be among the project's documents
         * @return the names
         */
        @NotNull
        static Names of(@NotNull final ProjectDocuments project,
                        @NotNull final ProjectDocument<CharacterContent> document) {
            final Map<String, String> keys = new HashMap<>();
            final Map<String, String> names = new HashMap<>();
            for (final ProjectDocument<CharacterContent> each : project.documents(NpcApi.CHARACTER)) {
                keys.putIfAbsent(each.id(), each.content().key());
                names.putIfAbsent(each.id(), each.name());
            }
            for (final ProjectDocument<CharacterContent> each : project.documents(NpcApi.ARCHETYPE)) {
                keys.putIfAbsent(each.id(), each.content().key());
                names.putIfAbsent(each.id(), each.name());
            }
            for (final ProjectDocument<RigContent> each : project.documents(NpcApi.RIG)) {
                names.putIfAbsent(each.id(), each.name());
            }
            keys.putIfAbsent(document.id(), document.content().key());
            names.putIfAbsent(document.id(), document.name());
            return new Names(keys, names);
        }

        /**
         * Names a document.
         *
         * @param id the document's id
         * @return the reference with the key and name the project knows, each empty if it does not
         */
        @NotNull
        ExportedRef ref(@NotNull final String id) {
            return new ExportedRef(id, Optional.ofNullable(this.keys.get(id)), Optional.ofNullable(this.names.get(id)));
        }
    }
}
