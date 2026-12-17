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

package de.splatgames.parison.server.content.archive.service.export;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.format.view.ExportViewDefinition;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A view format as an export offers it: the format another module contributed for an export view, together with the
 * view's declaration on the document type, which maps each document to what the format writes.
 *
 * <p>The format never sees the stored document. The export maps a document once per view with
 * {@link DocumentViews} and hands the same view record to every format of the view; what the format writes is checked
 * with {@link #problem(FileSet, int, long)} like any contributed format's files.
 *
 * <p>Instances are immutable and thread-safe as far as the mapper and the format are.
 *
 * @param view        the view as the document type declares it
 * @param contributed the format as its module contributed it, for the same view
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ViewedFormat(@NotNull ExportViewDefinition<?, ?> view, @NotNull ContributedViewFormat<?> contributed) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the format was contributed for another view
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ViewedFormat {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(contributed, "contributed");
        if (!view.ref().equals(contributed.view())) {
            throw new IllegalArgumentException("The format " + contributed.format().name() + " was contributed for "
                    + contributed.view() + ", not for " + view.ref());
        }
    }

    /**
     * Pairs a view's declaration with a format contributed for it.
     *
     * @param view        the view as the document type declares it
     * @param contributed the format as its module contributed it
     * @return the offered format
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the format was contributed for another view
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ViewedFormat of(@NotNull final ExportViewDefinition<?, ?> view,
                                  @NotNull final ContributedViewFormat<?> contributed) {
        return new ViewedFormat(view, contributed);
    }

    /**
     * Returns the format's name.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return this.contributed.format().name();
    }

    /**
     * Returns the files the format declares it writes.
     *
     * @return the shape
     */
    @NotNull
    public ExportShape shape() {
        return this.contributed.format().shape();
    }

    /**
     * Returns the module that contributed the format.
     *
     * @return the contributor
     */
    @NotNull
    public ModuleId contributor() {
        return this.contributed.contributor();
    }

    /**
     * Returns the id of the format within the server, {@code <view id>/<format name>}, as a skipped contribution
     * names it.
     *
     * @return the id
     */
    @NotNull
    public String id() {
        return this.view.ref().id() + "/" + this.name();
    }

    /**
     * Checks what the format wrote for one document.
     *
     * @param files    what the format returned
     * @param maxFiles the most files a format may write for one document
     * @param maxBytes the most bytes a format may write for one document
     * @return what is wrong, to name in the log; {@code null} if the files may go into the archive
     */
    @Nullable
    public String problem(@Nullable final FileSet files, final int maxFiles, final long maxBytes) {
        if (files == null) {
            return "returned no file set";
        }
        if (files.size() > maxFiles) {
            return "wrote " + files.size() + " files, more than the " + maxFiles + " a format may write";
        }
        if (files.byteCount() > maxBytes) {
            return "wrote " + files.byteCount() + " bytes, more than the " + maxBytes + " a format may write";
        }
        return this.shape().problemWith(files);
    }
}
