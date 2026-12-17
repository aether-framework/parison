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

package de.splatgames.parison.server.platform.releases.herald;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.ParisonPlace;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.release.ChangeKind;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * A newsletter sketch for the release tests: people write pages or draw sketches, and five releases from 0.9.0 to
 * 1.2.0 carry highlights for each activity, a patch, entries for everyone, for administrators and for a document
 * type, a screenshot in two themes, a documentation link, and entries that open Parison's own places: the project's
 * export for everyone and the server's modules for administrators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HeraldModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.herald");

    /**
     * The page document type.
     */
    public static final DocumentType<Page> PAGE = DocumentType.of(ID, "page", Page.class);

    /**
     * The sketch document type.
     */
    public static final DocumentType<Sketch> SKETCH = DocumentType.of(ID, "sketch", Sketch.class);

    /**
     * Creates the module.
     */
    public HeraldModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.2.0").requiresHost("^0.1").displayName("Herald").displayName("de", "Herold");
        module.document(PAGE).displayName("Page").data(Data.CURRENT, new Data()).initial(Page::empty);
        module.document(SKETCH).data(Data.CURRENT, new Data()).initial(Sketch::empty);
        module.activity("write").displayName("Write pages").areas(PAGE);
        module.activity("draw").displayName("Draw sketches").areas(SKETCH);
        module.illustration("herald");
        module.screenshot("bulk").alt("Three pages selected").alt("de", "Drei ausgewählte Seiten").dark();
        module.screenshot("bulk-two").alt("Two pages written at once").alt("de", "Zwei Seiten auf einmal");
        module.frames("bulk-steps").frame("bulk").caption("Select the pages").caption("de", "Wähle die Seiten")
                .and().frame("bulk-two").caption("Write once").caption("de", "Schreibe einmal").and();
        module.clip("draw").alt("A sketch drawn stroke by stroke").alt("de", "Eine Skizze, Strich für Strich")
                .transcript("The pen draws three strokes, and each follows it.")
                .transcript("de", "Der Stift zieht drei Striche, und jeder folgt ihm.");
        module.area("pages").name("Pages").name("de", "Seiten");
        module.release("1.2.0").on("2026-11-28")
                .headline("Pages, written together").headline("de", "Seiten, gemeinsam geschrieben")
                .lead("Several pages take one text at once.").lead("de", "Mehrere Seiten nehmen einen Text auf.")
                .highlight("pages").title("Write several pages at once").title("de", "Mehrere Seiten auf einmal")
                .text("Select pages and write on all of them.").text("de", "Wähle Seiten aus und schreibe auf alle.")
                .illustration("herald").screenshot("bulk").forActivities("write").opens(PAGE).in("pages")
                .documentation("https://docs.example.com/herald/pages").and()
                .highlight(ChangeKind.IMPROVED, "sketches").title("Sketches draw faster")
                .text("Strokes follow the pen.").clip("draw").wide()
                .forActivities("draw").and()
                .entry(ChangeKind.FIXED, "everyone-fix").text("Page numbers are right again.").forEveryone()
                .opens(ParisonPlace.PROJECT_EXPORT).and()
                .entry(ChangeKind.ACTION_NEEDED, "export-format").text("The export writes pages as a list.")
                .forAdministrators().opens(ParisonPlace.SERVER_MODULES).and()
                .entry(ChangeKind.CHANGED, "sketch-type").text("Sketches keep their layers.")
                .forDocumentTypes(SKETCH).and()
                .entry(ChangeKind.SECURITY, "private-pages").text("Private pages stay hidden from viewers.")
                .forAdministrators();
        module.release("1.1.1").entry(ChangeKind.FIXED, "patch-fix").text("Saving a long page works.");
        module.release("1.1.0")
                .highlight("h1").title("H1").text("H1.").frames("bulk-steps").forActivities("write").and()
                .highlight("h2").title("H2").text("H2.").forActivities("write").and()
                .highlight("h3").title("H3").text("H3.").forActivities("write");
        module.release("1.0.0")
                .highlight("old1").title("Old 1").text("Old 1.").forActivities("write").and()
                .highlight("old2").title("Old 2").text("Old 2.").forActivities("write");
        module.release("0.9.0").highlight("ancient").title("Ancient").text("Ancient.").forActivities("write");
    }

    /**
     * A page of lines.
     *
     * @param lines the lines
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Page(@NotNull List<String> lines) {

        /**
         * Returns an empty page.
         *
         * @return a page without lines
         */
        @NotNull
        public static Page empty() {
            return new Page(List.of());
        }
    }

    /**
     * A sketch of strokes.
     *
     * @param strokes the strokes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sketch(@NotNull List<String> strokes) {

        /**
         * Returns an empty sketch.
         *
         * @return a sketch without strokes
         */
        @NotNull
        public static Sketch empty() {
            return new Sketch(List.of());
        }
    }

    /**
     * The data versions of both types: the current one is 2.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Data implements DataFixerBootstrap {

        /**
         * The current data version.
         */
        public static final DataVersion CURRENT = new DataVersion(2);

        /**
         * Creates the bootstrap.
         */
        public Data() {
        }

        /**
         * Registers the one schema.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
        }

        /**
         * Registers no fixes.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // The tests store older documents directly; nothing migrates them.
        }
    }
}
