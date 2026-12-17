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
import de.splatgames.parison.npc.api.rig.Animation;
import de.splatgames.parison.npc.api.rig.BodyType;
import de.splatgames.parison.npc.api.rig.Direction;
import de.splatgames.parison.npc.api.rig.Foot;
import de.splatgames.parison.npc.api.rig.Part;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.rig.Rule;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * Checks that a rig names only what it has: the directions of its animations, the slots of its bodies' draw orders,
 * the bodies and palettes of its parts, the slots and parts of its rules, and that the foot lies inside the frame.
 *
 * <p>The rig's own constructor leaves these to the check, so that two people changing a rig at the same time can
 * always store the result; drawing passes over what is not there.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RigCheck implements DocumentCheck<RigContent> {

    /**
     * The code of a reference to something the rig does not have.
     */
    @NotNull
    public static final String UNKNOWN = "rig-unknown";

    /**
     * The code of a foot that lies outside the frame.
     */
    @NotNull
    public static final String FOOT_OUTSIDE = "foot-outside";

    /**
     * Creates the check.
     */
    public RigCheck() {
        // No state: the check reads only the document.
    }

    /**
     * Reports what the rig names but does not have.
     *
     * @param document the rig
     * @param context  where problems are reported
     */
    @Override
    public void check(@NotNull final ProjectDocument<RigContent> document, @NotNull final CheckContext context) {
        Objects.requireNonNull(context, "context");
        final RigContent rig = Objects.requireNonNull(document, "document").content();
        final Foot foot = rig.foot();
        if ((long) foot.x() + foot.width() > rig.frameWidth() || (long) foot.y() + foot.height() > rig.frameHeight()) {
            context.report(Problem.error(FOOT_OUTSIDE, Place.of(document, DocumentPath.ROOT.property("foot")),
                    "The foot reaches outside the " + rig.frameWidth() + " by " + rig.frameHeight() + " frame")
                    .translated("de", "Der Fußpunkt reicht über den Frame von " + rig.frameWidth() + " × "
                            + rig.frameHeight() + " hinaus")
                    .translated("ja", "足元が " + rig.frameWidth() + " × " + rig.frameHeight()
                            + " のフレームからはみ出しています"));
        }
        final Set<String> directions = rig.directions().stream().map(Direction::key).collect(Collectors.toSet());
        for (final Animation animation : rig.animations()) {
            for (final String direction : animation.directions()) {
                if (!directions.contains(direction)) {
                    unknown(document, context, DocumentPath.ROOT.property("animations"),
                            "The animation '" + animation.key() + "' faces the unknown direction '" + direction + "'",
                            "Die Animation „" + animation.key() + "“ zeigt in die unbekannte Richtung „" + direction
                                    + "“",
                            "アニメーション「" + animation.key() + "」が未知の向き「" + direction + "」を使っています");
                }
            }
        }
        for (final BodyType body : rig.bodyTypes()) {
            for (final String slot : body.drawOrder()) {
                if (rig.slot(slot).isEmpty()) {
                    unknown(document, context, DocumentPath.ROOT.property("bodyTypes"),
                            "The body '" + body.key() + "' draws the unknown slot '" + slot + "'",
                            "Der Körper „" + body.key() + "“ zeichnet den unbekannten Slot „" + slot + "“",
                            "体型「" + body.key() + "」が未知のスロット「" + slot + "」を描いています");
                }
            }
        }
        final DocumentPath parts = DocumentPath.ROOT.property("parts");
        for (final Part part : rig.parts()) {
            for (final String body : part.bodyTypes()) {
                if (rig.bodyType(body).isEmpty()) {
                    unknown(document, context, parts.element(part.id()),
                            "The part '" + part.name() + "' fits the unknown body '" + body + "'",
                            "Das Teil „" + part.name() + "“ passt zum unbekannten Körper „" + body + "“",
                            "パーツ「" + part.name() + "」が未知の体型「" + body + "」に合わせてあります");
                }
            }
            for (final String palette : part.palettes()) {
                if (rig.palette(palette).isEmpty()) {
                    unknown(document, context, parts.element(part.id()),
                            "The part '" + part.name() + "' is drawn in the unknown palette '" + palette + "'",
                            "Das Teil „" + part.name() + "“ ist in der unbekannten Palette „" + palette
                                    + "“ gezeichnet",
                            "パーツ「" + part.name() + "」が未知のパレット「" + palette + "」で描かれています");
                }
            }
        }
        for (final Rule rule : rig.rules()) {
            checkRule(document, context, rig, rule);
        }
    }

    /**
     * Reports what a rule names but the rig does not have.
     *
     * @param document the rig's document
     * @param context  where problems are reported
     * @param rig      the rig
     * @param rule     the rule
     */
    private static void checkRule(@NotNull final ProjectDocument<RigContent> document,
                                  @NotNull final CheckContext context, @NotNull final RigContent rig,
                                  @NotNull final Rule rule) {
        final DocumentPath path = DocumentPath.ROOT.property("rules").element(rule.id());
        final String name = "The rule '" + rule.name() + "'";
        final String german = "Die Regel „" + rule.name() + "“";
        final String japanese = "ルール「" + rule.name() + "」";
        if (rig.slot(rule.slot()).isEmpty()) {
            unknown(document, context, path, name + " watches the unknown slot '" + rule.slot() + "'",
                    german + " beobachtet den unbekannten Slot „" + rule.slot() + "“",
                    japanese + "が未知のスロット「" + rule.slot() + "」を監視しています");
        }
        for (final String part : rule.parts()) {
            if (rig.part(part).isEmpty()) {
                unknown(document, context, path, name + " is fired by a part the rig does not have",
                        german + " wird von einem Teil ausgelöst, das das Rig nicht hat",
                        japanese + "は、リグにないパーツで発動します");
            }
        }
        for (final String slot : rule.hides()) {
            if (rig.slot(slot).isEmpty()) {
                unknown(document, context, path, name + " hides the unknown slot '" + slot + "'",
                        german + " blendet den unbekannten Slot „" + slot + "“ aus",
                        japanese + "が未知のスロット「" + slot + "」を隠しています");
            }
        }
        rule.swaps().forEach((from, to) -> {
            if (rig.part(from).isEmpty() || rig.part(to).isEmpty()) {
                unknown(document, context, path, name + " swaps a part the rig does not have",
                        german + " tauscht ein Teil, das das Rig nicht hat",
                        japanese + "は、リグにないパーツを入れ替えます");
            }
        });
    }

    /**
     * Reports a reference to something the rig does not have.
     *
     * @param document the rig's document
     * @param context  where problems are reported
     * @param path     where the reference is
     * @param message  what is wrong, in English
     * @param german   what is wrong, in German
     * @param japanese what is wrong, in Japanese
     */
    private static void unknown(@NotNull final ProjectDocument<RigContent> document,
                                @NotNull final CheckContext context, @NotNull final DocumentPath path,
                                @NotNull final String message, @NotNull final String german,
                                @NotNull final String japanese) {
        context.report(Problem.warning(UNKNOWN, Place.of(document, path), message).translated("de", german)
                .translated("ja", japanese));
    }
}
