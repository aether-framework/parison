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

package de.splatgames.parison.cutscene.export;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The action that lists the formats a scene can be exported into, so that the browser and agents offer each by its
 * name and what it is for.
 *
 * <p>The open format comes first, then every format the project's modules contribute, as
 * {@link CutsceneApi#EXPORTS} lists them. The names and descriptions come in English, German and Japanese where the
 * format has them; English is always there for a name.</p>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportFormatsAction {

    /**
     * Lists the formats; it reads nothing of a scene and changes nothing.
     */
    @NotNull
    public static final ActionRef<ListFormats, ExportFormats> FORMATS = ActionRef.of(CutsceneApi.ID,
            "export_formats", 1, ListFormats.class, ExportFormats.class);

    /**
     * Not instantiable.
     */
    private ExportFormatsAction() {
    }

    /**
     * Registers the action.
     *
     * @param module the module's definition
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.action(FORMATS, ExportFormatsAction::list)
                .title("List the formats of scene exports")
                .intent(ToolIntent.READ);
    }

    /**
     * Lists the formats of the project.
     *
     * @param call the call
     * @return the formats; empty when the project has no exports of scenes
     */
    @NotNull
    private static ExportFormats list(@NotNull final ActionCall<ListFormats> call) {
        final List<ExportFormat> formats = call.services().find(CutsceneApi.EXPORTS).map(SceneExports::formats)
                .orElse(List.of()).stream().map(ExportFormatsAction::described).toList();
        final List<LeftOut> left = call.services().find(CutsceneApi.EXPORTS).map(SceneExports::leftOut)
                .orElse(Map.of()).entrySet().stream().map(clash -> new LeftOut(clash.getKey(), clash.getValue()))
                .toList();
        return new ExportFormats(formats, left);
    }

    /**
     * Describes one format.
     *
     * @param format the format
     * @return its name and words
     */
    @NotNull
    private static ExportFormat described(@NotNull final SceneFormat format) {
        final Map<String, String> title = new HashMap<>(format.displayNameTranslations());
        title.put("en", format.displayName());
        final Map<String, String> description = new HashMap<>();
        format.description().ifPresent(english -> {
            description.putAll(format.descriptionTranslations());
            description.put("en", english);
        });
        return new ExportFormat(format.name(), title, description);
    }

    /**
     * What the list is asked with: nothing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ListFormats() {
    }

    /**
     * The formats, the open one first, and the names left out because they clash.
     *
     * @param formats the formats
     * @param left    the names no export offers: more than one module contributes a format under each, or a module
     *                took the open format's name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ExportFormats(@NotNull @ToolField("The formats, the open one first") List<ExportFormat> formats,
                                @NotNull @ToolField("The names left out, because more than one module offers a format "
                                        + "under each or a module took the name of the open format") List<LeftOut>
                                        left) {

        /**
         * Checks the formats and the names left out and copies them.
         *
         * @throws NullPointerException if a list is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ExportFormats {
            formats = List.copyOf(formats);
            left = List.copyOf(left);
        }
    }

    /**
     * A name no export offers, with the modules that contribute a format under it.
     *
     * @param name    the name
     * @param modules the ids of the modules, sorted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record LeftOut(@NotNull @ToolField("The name of the formats") String name,
                          @NotNull @ToolField("The ids of the modules that offer a format under it") List<String>
                                  modules) {

        /**
         * Checks the name and copies the modules.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public LeftOut {
            Objects.requireNonNull(name, "name");
            modules = List.copyOf(modules);
        }
    }

    /**
     * One format.
     *
     * @param name        the name the export is asked with, such as {@code parison-scene}
     * @param title       the name people read, by language; always with {@code en}
     * @param description what the format is for, by language; empty when the format says nothing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ExportFormat(@NotNull @ToolField("The name the export is asked with") String name,
                               @NotNull @ToolField("The name people read, by language") Map<String, String> title,
                               @NotNull @ToolField("What the format is for, by language") Map<String, String>
                                       description) {

        /**
         * Checks the components and copies the maps.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ExportFormat {
            Objects.requireNonNull(name, "name");
            title = Map.copyOf(title);
            description = Map.copyOf(description);
        }
    }
}
