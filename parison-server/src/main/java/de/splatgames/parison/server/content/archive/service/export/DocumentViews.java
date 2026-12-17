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

import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.view.ExportViewDefinition;
import de.splatgames.parison.module.api.format.view.ExportViewMapper;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The export views of one document during one export: each view is mapped at most once, on first use, and the same
 * record goes to every format of the view.
 *
 * <p>The module that declares a view maps with its own context; a format writes with the context its caller hands in,
 * its contributor's. A mapping that fails, returns {@code null} or returns a record of another class fails every
 * format of the view for this document with the same {@link ViewMappingException}, and is not tried again.
 *
 * <p>Instances belong to one export of one document and are not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DocumentViews {

    /**
     * Logs refusal answers that failed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(DocumentViews.class);

    /**
     * The document.
     */
    @NotNull
    private final ProjectDocument<?> document;

    /**
     * The context the view's module maps in.
     */
    @NotNull
    private final FormatContext context;

    /**
     * The views made so far, a record or the failure, by view.
     */
    @NotNull
    private final Map<ExportViewRef<?, ?>, Object> made = new HashMap<>();

    /**
     * Creates the views of a document.
     *
     * @param document the document
     * @param context  the context of the module that declares the views
     */
    private DocumentViews(@NotNull final ProjectDocument<?> document, @NotNull final FormatContext context) {
        this.document = document;
        this.context = context;
    }

    /**
     * Returns the views of one document, none mapped yet.
     *
     * @param document the document
     * @param context  the context the document's own module maps in
     * @return the views
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static DocumentViews of(@NotNull final ProjectDocument<?> document, @NotNull final FormatContext context) {
        return new DocumentViews(Objects.requireNonNull(document, "document"),
                Objects.requireNonNull(context, "context"));
    }

    /**
     * Asks a view format whether it refuses the document, judged on the view.
     *
     * <p>A refusal answer that throws counts as none, as for every format: the format then fails while writing, where
     * the failure is reported, or writes.
     *
     * @param format the format
     * @return the refusal, or {@code null} if the format writes the document
     * @throws ViewMappingException if the view cannot be made
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public FormatRefusal refusal(@NotNull final ViewedFormat format) {
        final Record view = this.view(format.view());
        try {
            return ((ViewFormat<Record>) format.contributed().format()).refusal(view).orElse(null);
        } catch (final RuntimeException | LinkageError failure) {
            LOG.warn("The format {} of {} failed while it was asked whether it refuses document {}; it is asked to "
                    + "write it", format.id(), format.contributor(), this.document.id(), failure);
            return null;
        }
    }

    /**
     * Lets a view format write the document's view.
     *
     * @param format  the format
     * @param context the context the format writes in, its contributor's
     * @return what the format returned, unchecked; see {@link ViewedFormat#problem(FileSet, int, long)}
     * @throws ViewMappingException if the view cannot be made
     * @throws RuntimeException     whatever the format throws
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public FileSet write(@NotNull final ViewedFormat format, @NotNull final FormatContext context) {
        final Record view = this.view(format.view());
        return ((ViewFormat<Record>) format.contributed().format()).write(view, context);
    }

    /**
     * Returns the document's view, mapping it on first use.
     *
     * @param declaration the view's declaration
     * @return the view
     * @throws ViewMappingException if the mapper failed now or earlier, returned nothing or another class
     */
    @NotNull
    private Record view(@NotNull final ExportViewDefinition<?, ?> declaration) {
        final ExportViewRef<?, ?> ref = declaration.ref();
        final Object known = this.made.computeIfAbsent(ref, key -> this.map(declaration));
        if (known instanceof final ViewMappingException failure) {
            throw failure;
        }
        return (Record) known;
    }

    /**
     * Maps the document to a view once.
     *
     * @param declaration the view's declaration
     * @return the view, or the failure
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object map(@NotNull final ExportViewDefinition<?, ?> declaration) {
        final ExportViewRef<?, ?> ref = declaration.ref();
        final Object view;
        try {
            view = ((ExportViewMapper) declaration.mapper()).map(this.document, this.context);
        } catch (final RuntimeException | LinkageError failure) {
            return new ViewMappingException(ref, "it failed: " + failure, failure);
        }
        if (view == null) {
            return new ViewMappingException(ref, "it returned no view", null);
        }
        if (!ref.view().isInstance(view)) {
            return new ViewMappingException(ref, "it returned a " + view.getClass().getName() + ", not a "
                    + ref.view().getName(), null);
        }
        return view;
    }
}
