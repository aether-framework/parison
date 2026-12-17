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

/**
 * Building a module's checked illustration as SVG elements, element by element and never from markup, with every
 * shape colored from the theme by its layer.
 *
 * @packageDocumentation
 */

import type { IllustrationNode } from "../../api/types.ts";

/** The SVG namespace. */
const SVG = "http://www.w3.org/2000/svg";

/** The elements a picture may have; anything else is left out with its children. */
const ELEMENTS: ReadonlySet<string> = new Set([
  "svg",
  "g",
  "defs",
  "path",
  "rect",
  "circle",
  "ellipse",
  "line",
  "polyline",
  "polygon",
  "clipPath",
  "mask",
]);

/** The attributes a picture may carry; anything else is left out. */
const ATTRIBUTES: ReadonlySet<string> = new Set([
  "viewBox",
  "preserveAspectRatio",
  "id",
  "d",
  "x",
  "y",
  "x1",
  "y1",
  "x2",
  "y2",
  "cx",
  "cy",
  "r",
  "rx",
  "ry",
  "width",
  "height",
  "points",
  "transform",
  "fill",
  "fill-opacity",
  "fill-rule",
  "stroke",
  "stroke-width",
  "stroke-opacity",
  "stroke-linecap",
  "stroke-linejoin",
  "stroke-dasharray",
  "stroke-dashoffset",
  "stroke-miterlimit",
  "opacity",
  "clip-path",
  "clip-rule",
  "mask",
  "clipPathUnits",
  "maskUnits",
  "maskContentUnits",
  "vector-effect",
  "data-layer",
  "data-scene",
]);

/** The color roles of a layer. */
export type LayerRole = "ink" | "accent" | "wash";

/** The CSS variable each color role is drawn with; the element showing the picture defines them. */
export const ROLE_COLORS: Readonly<Record<LayerRole, string>> = {
  ink: "var(--illustration-ink)",
  accent: "var(--illustration-accent)",
  wash: "var(--illustration-wash)",
};

/** A reference to an element of the same picture, `url(#id)`, its id quoted or not. */
const LOCAL_REFERENCE = /url\(\s*(['"]?)#([A-Za-z0-9_.:-]+)\1\s*\)/g;

/** Any reference that leaves the picture. */
const FOREIGN_REFERENCE = /url\((?!\s*['"]?#)/i;

/**
 * Tells whether a text names a color role.
 *
 * @param value - the text
 * @returns whether it is ink, accent or wash
 */
function isRole(value: string | undefined): value is LayerRole {
  return value === "ink" || value === "accent" || value === "wash";
}

/**
 * Builds a picture as SVG elements.
 *
 * @remarks
 * The server already checked the picture; the shell checks again, because what it puts into the page is its own
 * responsibility: only the elements and attributes of the allow-list are made, a reference may only point into the
 * picture, and nothing becomes markup. Every `id` and every `url(#id)` is prefixed, so the same picture can be shown
 * twice on one page. Every shape inside a `data-layer` is filled and stroked with its role's color, except where it
 * says `none`; masks and clip paths keep their own colors, which only say what shows.
 *
 * @example
 * ```ts
 * const svg = buildPicture(document, illustration.picture, "illustration-3");
 * host.replaceChildren(svg);
 * ```
 *
 * @param document - the document to make the elements in
 * @param node - the picture's root element
 * @param prefix - what every id is prefixed with, unique on the page
 * @returns the svg element, or `null` when the root is not an svg
 */
export function buildPicture(document: Document, node: IllustrationNode, prefix: string): SVGSVGElement | null {
  if (node.name !== "svg") {
    return null;
  }
  const built = buildNode(document, node, prefix, null);
  return built as SVGSVGElement | null;
}

/**
 * Builds one element and its children.
 *
 * @param document - the document
 * @param node - the element
 * @param prefix - the id prefix
 * @param role - the color role it inherits, or `null` outside a layer and inside masks and clip paths
 * @returns the element, or `null` when it is not allowed
 */
function buildNode(document: Document, node: IllustrationNode, prefix: string, role: LayerRole | null): Element | null {
  if (!ELEMENTS.has(node.name)) {
    return null;
  }
  const element = document.createElementNS(SVG, node.name);
  const layer = node.attributes["data-layer"];
  const own: LayerRole | null = node.name === "mask" || node.name === "clipPath" || node.name === "defs" ? null : isRole(layer) ? layer : role;
  for (const [name, raw] of Object.entries(node.attributes)) {
    if (!ATTRIBUTES.has(name) || typeof raw !== "string") {
      continue;
    }
    // A backslash can spell a reference as a CSS escape (\75rl for url) that no pattern sees; no attribute needs one.
    if (FOREIGN_REFERENCE.test(raw) || raw.includes("\\")) {
      continue;
    }
    let value = raw.replace(LOCAL_REFERENCE, (_match, _quote: string, id: string) => `url(#${prefix}-${id})`);
    if (name === "id") {
      value = `${prefix}-${raw}`;
    }
    if (own !== null && (name === "fill" || name === "stroke")) {
      // Painted with the role's color by style, which presentation attributes cannot do with a variable.
      if (raw.trim() !== "none") {
        (element as SVGElement).style.setProperty(name, ROLE_COLORS[own]);
      } else {
        element.setAttribute(name, "none");
      }
      continue;
    }
    element.setAttribute(name, value);
  }
  if (isRole(layer) && own !== null && node.attributes["fill"] === undefined) {
    // A shape without a fill of its own takes the layer's.
    (element as SVGElement).style.setProperty("fill", ROLE_COLORS[own]);
  }
  for (const child of node.children) {
    const built = buildNode(document, child, prefix, own);
    if (built !== null) {
      element.appendChild(built);
    }
  }
  return element;
}

/**
 * Returns the size of a picture from its `viewBox`.
 *
 * @param node - the picture's root element
 * @returns its origin, width and height; a 160 by 100 box when the `viewBox` cannot be read
 */
export function viewBoxOf(node: IllustrationNode): { readonly x: number; readonly y: number; readonly width: number; readonly height: number } {
  const parts = (node.attributes["viewBox"] ?? "").trim().split(/[\s,]+/).map(Number);
  const [x = 0, y = 0, width = 160, height = 100] = parts.length === 4 && parts.every((part) => Number.isFinite(part)) ? parts : [0, 0, 160, 100];
  return { x, y, width: width > 0 ? width : 160, height: height > 0 ? height : 100 };
}
