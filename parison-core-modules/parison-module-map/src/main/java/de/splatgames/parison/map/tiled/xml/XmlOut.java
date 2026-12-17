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

package de.splatgames.parison.map.tiled.xml;

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.KeptAttribute;
import de.splatgames.parison.map.api.form.KeptElement;
import de.splatgames.parison.map.api.form.KeptSpace;
import de.splatgames.parison.map.api.form.SourceForm;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes a Tiled XML file the way Tiled's writer does, and the way the file it was read from did where an element's
 * form says so.
 *
 * <p>Tiled starts every element on a new line, indented by one space per level, writes an element without content
 * as {@code <name/>}, and writes text right after the start tag and the end tag right after the text. A form puts
 * back the order and text of attributes, attributes and children the reader did not know, and white space; the
 * file's form puts back its line ending, its text before the root, a byte order mark and its final line break.
 *
 * <p>A writer belongs to one file and one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XmlOut {

    /**
     * The text written so far, with {@code \n} line endings.
     */
    @NotNull
    private final StringBuilder out = new StringBuilder(1 << 16);

    /**
     * The elements open, innermost first.
     */
    @NotNull
    private final Deque<Open> open = new ArrayDeque<>();

    /**
     * The layout of the whole file.
     */
    @NotNull
    private final FileForm file;

    /**
     * Starts a file.
     *
     * @param file the layout of the whole file
     */
    XmlOut(@NotNull final FileForm file) {
        this.file = file;
        this.out.append(file.declaration().orElse(XmlIn.DECLARATION));
    }

    /**
     * Starts an element.
     *
     * @param name  the element's name
     * @param attrs the attributes Tiled writes for it, in Tiled's order
     * @param form  how the file it was read from wrote it, if differently
     * @return this writer
     */
    @NotNull
    XmlOut start(@NotNull final String name,
                 @NotNull final List<Attr> attrs,
                 @NotNull final Optional<SourceForm> form) {
        final Open parent = this.open.peek();
        if (parent != null) {
            this.beforeChild(parent);
        }
        this.out.append('<').append(name);
        writeAttributes(this.out, attrs, form.orElse(null));
        this.open.push(new Open(name, this.open.size(), form.orElse(null)));
        return this;
    }

    /**
     * Writes text inside the element last started, escaped.
     *
     * @param text the text
     * @return this writer
     */
    @NotNull
    XmlOut text(@NotNull final String text) {
        return this.raw(XmlIn.escapeText(text));
    }

    /**
     * Writes text inside the element last started as it is, already escaped.
     *
     * @param text the text
     * @return this writer
     */
    @NotNull
    XmlOut raw(@NotNull final String text) {
        final Open current = this.require();
        if (current.startOpen) {
            this.out.append('>');
            current.startOpen = false;
        }
        current.text = true;
        this.out.append(text);
        return this;
    }

    /**
     * Writes the properties of the element last started, at the place its form gives them, or now.
     *
     * @param write writes the {@code <properties>} element
     * @return this writer
     */
    @NotNull
    XmlOut properties(@NotNull final Runnable write) {
        final Open current = this.require();
        if (current.propertiesAt < 0 || current.propertiesAt <= current.children) {
            write.run();
        } else {
            current.deferred = write;
        }
        return this;
    }

    /**
     * Ends the element last started.
     *
     * @return this writer
     */
    @NotNull
    XmlOut end() {
        final Open current = this.require();
        this.flushKept(current, true);
        final String space = current.space(current.children);
        if (current.startOpen && current.children == 0 && space == null) {
            this.out.append("/>");
        } else {
            if (current.startOpen) {
                this.out.append('>');
            }
            if (!current.text || current.children > 0) {
                this.out.append(space != null ? space : current.children > 0 ? "\n" + " ".repeat(current.depth)
                        : "");
            }
            this.out.append("</").append(current.name).append('>');
        }
        this.open.pop();
        return this;
    }

    /**
     * Writes a whole element without children or text.
     *
     * @param name  the element's name
     * @param attrs the attributes Tiled writes
     * @param form  how the file wrote it, if differently
     * @return this writer
     */
    @NotNull
    XmlOut empty(@NotNull final String name,
                 @NotNull final List<Attr> attrs,
                 @NotNull final Optional<SourceForm> form) {
        return this.start(name, attrs, form).end();
    }

    /**
     * Finishes the file and returns its bytes.
     *
     * @return the file in UTF-8, with the file's line ending
     * @throws IllegalStateException if an element is still open
     */
    @NotNull
    byte[] finish() {
        if (!this.open.isEmpty()) {
            throw new IllegalStateException("The element <" + this.open.peek().name + "> is still open");
        }
        if (this.file.epilog().isPresent()) {
            this.out.append(this.file.epilog().get());
        } else if (this.file.finalNewline()) {
            this.out.append('\n');
        }
        String text = this.out.toString();
        if ("\r\n".equals(this.file.newline())) {
            text = text.replace("\n", "\r\n");
        }
        if (this.file.byteOrderMark()) {
            text = "﻿" + text;
        }
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Writes what comes before a child of an element: the kept children due before it, the start tag's end, and the
     * white space.
     *
     * @param parent the element the child belongs to
     */
    private void beforeChild(@NotNull final Open parent) {
        this.flushKept(parent, false);
        if (parent.startOpen) {
            this.out.append('>');
            parent.startOpen = false;
        }
        this.out.append(parent.lead(parent.children));
        parent.children++;
    }

    /**
     * Writes the kept children of an element whose index has come, and its properties if their place has come.
     *
     * @param parent the element
     * @param all    whether to write everything left, as before the end tag
     */
    private void flushKept(@NotNull final Open parent, final boolean all) {
        while (true) {
            if (parent.deferred != null && (all || parent.propertiesAt <= parent.children)) {
                final Runnable deferred = parent.deferred;
                parent.deferred = null;
                if (!all || parent.keptIndex >= parent.kept.size()
                        || parent.kept.get(parent.keptIndex).index() > parent.children) {
                    deferred.run();
                    continue;
                }
                parent.deferred = deferred;
            }
            if (parent.keptIndex < parent.kept.size()
                    && (all || parent.kept.get(parent.keptIndex).index() <= parent.children)) {
                final KeptElement element = parent.kept.get(parent.keptIndex++);
                if (parent.startOpen) {
                    this.out.append('>');
                    parent.startOpen = false;
                }
                this.out.append(parent.lead(parent.children)).append(element.xml());
                parent.children++;
                continue;
            }
            return;
        }
    }

    /**
     * Returns the element last started.
     *
     * @return the element
     * @throws IllegalStateException if none is open
     */
    @NotNull
    private Open require() {
        final Open current = this.open.peek();
        if (current == null) {
            throw new IllegalStateException("No element is open");
        }
        return current;
    }

    /**
     * Writes an element's attributes: in the form's order where it gives one, with kept texts and kept attributes,
     * and Tiled's attributes after them.
     *
     * @param out   the text to append to
     * @param attrs the attributes Tiled writes, in Tiled's order
     * @param form  the element's form, or {@code null}
     */
    static void writeAttributes(@NotNull final StringBuilder out,
                                @NotNull final List<Attr> attrs,
                                @Nullable final SourceForm form) {
        if (form == null) {
            for (final Attr attr : attrs) {
                if (!attr.omit()) {
                    appendAttribute(out, attr.name(), attr.text());
                }
            }
            return;
        }
        final Set<String> written = new HashSet<>();
        for (final String name : form.order()) {
            final Attr known = find(attrs, name);
            if (known != null && (!known.omit() || wroteDefault(known, form))) {
                appendAttribute(out, name, textOf(known, form));
                written.add(name);
                continue;
            }
            if (known != null) {
                written.add(name);
            }
            for (final KeptAttribute kept : form.attributes()) {
                if (kept.name().equals(name)) {
                    appendAttribute(out, name, kept.value());
                    written.add(name);
                    break;
                }
            }
        }
        for (final Attr attr : attrs) {
            if (!attr.omit() && !written.contains(attr.name()) && !leftOut(attr, form)) {
                appendAttribute(out, attr.name(), textOf(attr, form));
            }
        }
    }

    /**
     * Tells whether the file wrote an attribute Tiled leaves out, for the value it still has: a kept text of the
     * attribute whose canonical text is the attribute's text now says so. An attribute that became its default since,
     * or that the version written leaves out, stays out.
     *
     * @param attr the attribute, which Tiled leaves out
     * @param form the element's form
     * @return {@code true} if the attribute is written as the file wrote it
     */
    private static boolean wroteDefault(@NotNull final Attr attr, @NotNull final SourceForm form) {
        return form.text(attr.name()).filter(kept -> kept.canonical().equals(attr.text())).isPresent();
    }

    /**
     * Tells whether the file left out an attribute Tiled writes, and its value is unchanged since: a kept text of an
     * attribute the order does not name, with nothing written, says so.
     *
     * @param attr the attribute, not named by the order
     * @param form the element's form
     * @return {@code true} if the attribute stays out
     */
    private static boolean leftOut(@NotNull final Attr attr, @NotNull final SourceForm form) {
        return form.text(attr.name()).filter(kept -> kept.written().isEmpty() && kept.canonical().equals(attr.text()))
                .isPresent();
    }

    /**
     * Returns the text to write for an attribute: the kept text while the value is unchanged, else Tiled's.
     *
     * @param attr the attribute
     * @param form the element's form
     * @return the text
     */
    @NotNull
    private static String textOf(@NotNull final Attr attr, @NotNull final SourceForm form) {
        return form.text(attr.name()).map(kept -> kept.textFor(attr.text())).orElse(attr.text());
    }

    /**
     * Finds an attribute by name.
     *
     * @param attrs the attributes
     * @param name  the name
     * @return the attribute, or {@code null}
     */
    @Nullable
    private static Attr find(@NotNull final List<Attr> attrs, @NotNull final String name) {
        for (final Attr attr : attrs) {
            if (attr.name().equals(name)) {
                return attr;
            }
        }
        return null;
    }

    /**
     * Appends one attribute.
     *
     * @param out   the text to append to
     * @param name  the name
     * @param value the value, unescaped
     */
    private static void appendAttribute(@NotNull final StringBuilder out,
                                        @NotNull final String name,
                                        @NotNull final String value) {
        out.append(' ').append(name).append("=\"").append(XmlIn.escapeAttribute(value)).append('"');
    }

    /**
     * An element being written.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Open {

        /**
         * The element's name.
         */
        @NotNull
        private final String name;

        /**
         * The element's depth, 0 for the root.
         */
        private final int depth;

        /**
         * The children kept by the form, by index.
         */
        @NotNull
        private final List<KeptElement> kept;

        /**
         * The white space kept by the form.
         */
        @NotNull
        private final List<KeptSpace> spaces;

        /**
         * The next kept child to write.
         */
        private int keptIndex;

        /**
         * The children written so far.
         */
        private int children;

        /**
         * Whether the start tag still lacks its {@code >}.
         */
        private boolean startOpen = true;

        /**
         * Whether text was written inside.
         */
        private boolean text;

        /**
         * The index the form gives the {@code <properties>} child, or -1 for where the writer puts them.
         */
        private final int propertiesAt;

        /**
         * Writes the properties, while they wait for their place.
         */
        @Nullable
        private Runnable deferred;

        /**
         * Starts an element.
         *
         * @param name  the name
         * @param depth the depth
         * @param form  the form, or {@code null}
         */
        private Open(@NotNull final String name, final int depth, @Nullable final SourceForm form) {
            this.name = name;
            this.depth = depth;
            this.kept = form == null ? List.of() : form.elements();
            this.spaces = form == null ? List.of() : form.spaces();
            this.propertiesAt = form == null ? -1 : form.propertiesAt().orElse(-1);
        }

        /**
         * Returns the white space before a child.
         *
         * @param index the child's index
         * @return the kept white space, or Tiled's
         */
        @NotNull
        private String lead(final int index) {
            final String space = this.space(index);
            return space != null ? space : "\n" + " ".repeat(this.depth + 1);
        }

        /**
         * Returns the kept white space at an index.
         *
         * @param index the index
         * @return the white space, or {@code null} if the form keeps none there
         */
        @Nullable
        private String space(final int index) {
            for (final KeptSpace space : this.spaces) {
                if (space.index() == index) {
                    return space.text();
                }
            }
            return null;
        }
    }
}
