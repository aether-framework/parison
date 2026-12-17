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


package de.splatgames.parison.npc.appearance;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.PartChoice;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.rig.Palette;
import de.splatgames.parison.npc.api.rig.Part;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.rig.Slot;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Checks that a character's or archetype's own look and its variants dress from what their rig offers: the rig
 * exists, the body is one of the rig's, every part is the rig's, goes into its slot and fits the body, every
 * required slot is filled and every recolor names a palette and ramp of the rig.
 *
 * <p>Only the document's own appearance is checked; an inherited one is checked where it is set. What the check
 * reports is passed over when the character is drawn.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AppearanceCheck implements DocumentCheck<CharacterContent> {

    /**
     * The code of a look whose rig does not exist.
     */
    @NotNull
    public static final String RIG_MISSING = "look-rig-missing";

    /**
     * The code of a look naming a body, palette or ramp its rig does not have.
     */
    @NotNull
    public static final String UNKNOWN = "look-unknown";

    /**
     * The code of a part that is not the rig's, goes into another slot or does not fit the body.
     */
    @NotNull
    public static final String PART_UNFIT = "look-part-unfit";

    /**
     * The code of a required slot left empty.
     */
    @NotNull
    public static final String SLOT_EMPTY = "look-slot-empty";

    /**
     * The path of the appearance in a character's document.
     */
    @NotNull
    private static final DocumentPath APPEARANCE = DocumentPath.ROOT.property("values").property("appearance");

    /**
     * Creates the check.
     */
    public AppearanceCheck() {
        // No state: the check reads the documents it is given.
    }

    /**
     * Reports what the document's own look and variants name but their rigs do not have.
     *
     * @param document the character or archetype
     * @param context  where problems are reported, and the project's rigs
     */
    @Override
    public void check(@NotNull final ProjectDocument<CharacterContent> document,
                      @NotNull final CheckContext context) {
        Objects.requireNonNull(context, "context");
        final Optional<Appearance> own = Objects.requireNonNull(document, "document").content().values().appearance();
        if (own.isEmpty()) {
            return;
        }
        final Look base = own.get().look();
        final Scope scope = new Scope(document, context);
        scope.look(base, APPEARANCE.property("look"), true);
        for (final Variant variant : own.get().variants()) {
            scope.look(variant.look(), APPEARANCE.property("variants").element(variant.id()).property("look"),
                    replaces(base, variant.look()));
        }
    }

    /**
     * Tells whether a variant's look replaces the base look while it applies, as
     * {@link de.splatgames.parison.npc.api.appearance.Composition#effective(Look, Look)} merges them: a variant that
     * changes the base slot by slot keeps the base's required parts, and a locked base stays, but a look that replaces
     * the base must fill the required slots itself.
     *
     * @param base the base look
     * @param over the variant's look
     * @return whether the variant's look is worn as it is
     */
    private static boolean replaces(@NotNull final Look base, @NotNull final Look over) {
        if (!(base instanceof final Look.Layered below)) {
            return true;
        }
        return !below.locked() && !(over instanceof final Look.Layered above && above.rig().equals(below.rig()));
    }

    /**
     * The document being checked and where its problems go.
     *
     * @param document the character or archetype
     * @param context  where problems are reported
     */
    private record Scope(@NotNull ProjectDocument<CharacterContent> document, @NotNull CheckContext context) {

        /**
         * Checks one look.
         *
         * @param look     the look
         * @param path     where the look is in the document
         * @param complete whether the look must fill the required slots itself
         */
        void look(@NotNull final Look look, @NotNull final DocumentPath path, final boolean complete) {
            final Optional<RigContent> rig = this.context.documents().documents(NpcApi.RIG).stream()
                    .filter(candidate -> candidate.id().equals(look.rig().rig().id()))
                    .map(ProjectDocument::content).findFirst();
            final DocumentPath inner = path.property(look instanceof Look.Layered ? "layered" : "sheet");
            if (rig.isEmpty()) {
                this.report(Problem.error(RIG_MISSING, this.place(inner.property("rig")),
                        "The look is drawn on a rig that does not exist")
                        .translated("de", "Das Aussehen ist auf einem Rig gezeichnet, das es nicht gibt")
                        .translated("ja", "見た目が存在しないリグで描かれています"));
                return;
            }
            this.recolors(rig.get(), look.recolors(), inner.property("recolors"));
            if (look instanceof final Look.Layered layered) {
                this.layered(rig.get(), layered, inner, complete);
            }
        }

        /**
         * Checks the body, the parts and the required slots of a dressed look.
         *
         * @param rig      the look's rig
         * @param look     the look
         * @param path     where the look's fields are in the document
         * @param complete whether the look must fill the required slots itself
         */
        private void layered(@NotNull final RigContent rig, @NotNull final Look.Layered look,
                             @NotNull final DocumentPath path, final boolean complete) {
            if (look.body().isPresent()) {
                if (rig.bodyType(look.bodyType()).isEmpty()) {
                    this.report(Problem.warning(UNKNOWN, this.place(path.property("bodyType")),
                            "The rig has no body '" + look.bodyType() + "'")
                            .translated("de", "Das Rig hat keinen Körper „" + look.bodyType() + "“")
                            .translated("ja", "リグに体型「" + look.bodyType() + "」がありません"));
                }
            } else if (complete && !rig.bodyTypes().isEmpty()) {
                this.report(Problem.warning(UNKNOWN, this.place(path.property("bodyType")),
                        "The look names no body; the rig has " + rig.bodyTypes().size() + " to choose from")
                        .translated("de", "Das Aussehen nennt keinen Körper; das Rig hat " + rig.bodyTypes().size()
                                + " zur Auswahl")
                        .translated("ja", "見た目に体型がありません。リグには選べる体型が " + rig.bodyTypes().size()
                                + " 個あります"));
            }
            for (final Map.Entry<String, PartChoice> entry : look.parts().entrySet()) {
                final String slot = entry.getKey();
                final Optional<Part> part = entry.getValue().part().rig().equals(look.rig().rig())
                        ? rig.part(entry.getValue().part().part()) : Optional.empty();
                final Problem problem;
                final Place place = this.place(path.property("parts").property(slot));
                if (part.isEmpty()) {
                    problem = Problem.warning(PART_UNFIT, place,
                                    "The part in the slot '" + slot + "' is not one of the rig's parts")
                            .translated("de", "Das Teil im Slot „" + slot + "“ gehört nicht zu den Teilen des Rigs")
                            .translated("ja", "スロット「" + slot + "」のパーツはリグのパーツではありません");
                } else if (!part.get().slot().equals(slot)) {
                    final String name = part.get().name();
                    problem = Problem.warning(PART_UNFIT, place, "The part '" + name + "' goes into the slot '"
                                    + part.get().slot() + "', not '" + slot + "'")
                            .translated("de", "Das Teil „" + name + "“ gehört in den Slot „" + part.get().slot()
                                    + "“, nicht in „" + slot + "“")
                            .translated("ja", "パーツ「" + name + "」はスロット「" + slot + "」ではなく「"
                                    + part.get().slot() + "」に入ります");
                } else if (!look.fits(part.get())) {
                    final String name = part.get().name();
                    problem = look.body()
                            .map(body -> Problem.warning(PART_UNFIT, place, "The part '" + name
                                            + "' does not fit the body '" + body + "'")
                                    .translated("de", "Das Teil „" + name + "“ passt nicht zum Körper „" + body + "“")
                                    .translated("ja", "パーツ「" + name + "」は体型「" + body + "」に合いません"))
                            .orElse(Problem.warning(PART_UNFIT, place, "The part '" + name
                                            + "' is made for some bodies, and the look names none")
                                    .translated("de", "Das Teil „" + name + "“ ist für bestimmte Körper gemacht, und "
                                            + "das Aussehen nennt keinen")
                                    .translated("ja", "パーツ「" + name + "」は特定の体型用ですが、見た目に体型がありません"));
                } else {
                    continue;
                }
                this.report(problem);
            }
            if (!complete) {
                return;
            }
            for (final Slot slot : rig.slots()) {
                if (slot.required() && !look.parts().containsKey(slot.key())) {
                    this.report(Problem.warning(SLOT_EMPTY, this.place(path.property("parts")),
                            "The slot '" + slot.name() + "' needs a part")
                            .translated("de", "Der Slot „" + slot.name() + "“ braucht ein Teil")
                            .translated("ja", "スロット「" + slot.name() + "」にパーツが必要です"));
                }
            }
        }

        /**
         * Checks that every recolor names a palette and one of its ramps.
         *
         * @param rig      the look's rig
         * @param recolors the look's ramp per palette
         * @param path     where the recolors are in the document
         */
        private void recolors(@NotNull final RigContent rig, @NotNull final Map<String, String> recolors,
                              @NotNull final DocumentPath path) {
            recolors.forEach((key, ramp) -> {
                final Optional<Palette> palette = rig.palette(key);
                if (palette.isEmpty()) {
                    this.report(Problem.warning(UNKNOWN, this.place(path.property(key)),
                            "The rig has no palette '" + key + "'")
                            .translated("de", "Das Rig hat keine Palette „" + key + "“")
                            .translated("ja", "リグにパレット「" + key + "」がありません"));
                } else if (palette.get().ramps().stream().noneMatch(candidate -> candidate.key().equals(ramp))) {
                    this.report(Problem.warning(UNKNOWN, this.place(path.property(key)),
                            "The palette '" + palette.get().name() + "' has no ramp '" + ramp + "'")
                            .translated("de", "Die Palette „" + palette.get().name() + "“ hat keine Farbreihe „" + ramp
                                    + "“")
                            .translated("ja", "パレット「" + palette.get().name() + "」にランプ「" + ramp
                                    + "」がありません"));
                }
            });
        }

        /**
         * Returns the place of a path in the document.
         *
         * @param path the path
         * @return the place
         */
        @NotNull
        private Place place(@NotNull final DocumentPath path) {
            return Place.of(this.document, path);
        }

        /**
         * Reports a problem.
         *
         * @param problem the problem
         */
        private void report(@NotNull final Problem problem) {
            this.context.report(problem);
        }
    }
}
