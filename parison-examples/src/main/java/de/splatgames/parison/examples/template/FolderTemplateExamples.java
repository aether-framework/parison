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

package de.splatgames.parison.examples.template;

import de.splatgames.parison.examples.tilemap.TilemapModule;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.template.FolderTemplate;
import de.splatgames.parison.module.api.template.FolderTemplateCheck;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for folder templates: {@link ModuleSpec#folderTemplate(String)}, {@link FolderTemplate#read(String)} and
 * {@link ModuleTester#folderTemplates()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FolderTemplateExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private FolderTemplateExamples() {
    }

    /**
     * Declares the map editor's folder template, a folder per region.
     *
     * @param module the specification to declare into
     */
    public static void declareFolderTemplate(@NotNull final ModuleSpec module) {
        // @start region="declareFolderTemplate"
        module.folderTemplate("by-region");
        // @end
    }

    /**
     * Reads a small template and counts its folders.
     *
     * @return the number of folders, 3
     */
    public static int readFolderTemplate() {
        // @start region="readFolderTemplate"
        final FolderTemplateCheck check = FolderTemplate.read("""
                name: By chapter
                folders:
                  - name: Chapters
                    folders:
                      - name: 01 Prologue
                  - name: Shared
                """);
        final int folders = check.require().folderCount();
        // @end
        return folders;
    }

    /**
     * Checks the map editor's folder templates against their files.
     *
     * @return the checked templates by name
     */
    @NotNull
    public static Map<String, FolderTemplate> testFolderTemplates() {
        // @start region="testFolderTemplates"
        final Map<String, FolderTemplate> templates = ModuleTester.of(TilemapModule.class).folderTemplates();
        // @end
        return templates;
    }
}
