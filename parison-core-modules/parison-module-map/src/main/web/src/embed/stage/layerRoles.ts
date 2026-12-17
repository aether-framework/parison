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
 * The layers whose role says that figures are sorted among their objects, found from the roles other modules contribute.
 *
 * @remarks
 * The server describes the contributions to `core.map/layer-roles@1` of the modules enabled in the project. A layer has
 * a role as on the server: its class wins when it is a role's id, else the first role whose names hold the layer's name
 * and that allows its kind. Which maps a role is meant for is decided by code of its module that only runs on the
 * server, so the browser does not ask. A description it cannot read is left out.
 *
 * @packageDocumentation
 */

import { useDescribedContributions } from "@parison/module-sdk";
import type { DescribedContribution } from "@parison/module-sdk";
import { useMemo, useState } from "react";

import type { LayerJson, MapHeadJson } from "../../model/head.ts";

/** The extension point layer roles are contributed to. */
export const LAYER_ROLES_POINT = "core.map/layer-roles@1";

/** A layer role another module contributes, as far as figures need it. */
export interface LayerRoleInfo {
  /** The role's id, `<contributor>:<name>`, which a layer carries as its class. */
  readonly id: string;
  /** The layer names that mean the role, in lower case. */
  readonly names: readonly string[];
  /** The kinds of layer it allows. */
  readonly layerKinds: readonly string[];
  /** Whether figures are sorted among the objects of its object layers. */
  readonly sorted: boolean;
}

/**
 * Keeps the texts of what should be a list of them.
 *
 * @param value - the value
 * @returns the texts; none for anything but a list
 */
function textsOf(value: unknown): string[] {
  return Array.isArray(value) ? value.filter((entry): entry is string => typeof entry === "string") : [];
}

/**
 * Reads one described role.
 *
 * @param item - the contribution
 * @returns the role, or `null` when its description is not readable
 */
export function readLayerRole(item: DescribedContribution): LayerRoleInfo | null {
  const data = item.data;
  if (typeof data !== "object" || data === null || Array.isArray(data)) {
    return null;
  }
  const json = data as Readonly<Record<string, unknown>>;
  if (typeof json.name !== "string" || json.name === "") {
    return null;
  }
  return {
    id: `${item.contributor}:${json.name}`,
    names: textsOf(json.names).map((name) => name.toLowerCase()),
    layerKinds: textsOf(json.layerKinds),
    sorted: json.figures === "sorted",
  };
}

/**
 * Finds the object layers figures are sorted in, those within groups included.
 *
 * @param layers - the map's layers as its head holds them
 * @param roles - the roles, in the server's order
 * @returns the layers' ids, bottom first
 */
export function sortedLayersOf(layers: readonly LayerJson[], roles: readonly LayerRoleInfo[]): readonly string[] {
  return layers.flatMap((layer) => {
    if (layer.kind !== "objects") {
      return sortedLayersOf(layer.layers, roles);
    }
    const name = layer.name.trim().toLowerCase();
    const role = roles.find((candidate) => candidate.id === layer.className)
      ?? roles.find((candidate) => candidate.layerKinds.includes(layer.kind) && candidate.names.includes(name));
    return role?.sorted === true ? [layer.id] : [];
  });
}

/**
 * Returns the layers of a map whose role says that figures are sorted among their objects.
 *
 * @param head - the map's head
 * @returns the layers' ids, bottom first, the same list until it says something else; none while the roles load, which
 *   `loading` tells
 */
export function useSortedLayers(head: MapHeadJson): { readonly sorted: readonly string[]; readonly loading: boolean } {
  const described = useDescribedContributions(LAYER_ROLES_POINT);
  const items = described.status === "ready" ? described.items : null;
  const found = useMemo(() => sortedLayersOf(head.layers, (items ?? []).map(readLayerRole).filter((role) => role !== null)), [items, head.layers]);
  const [kept, setKept] = useState(found);
  if (kept !== found && (kept.length !== found.length || found.some((id, index) => id !== kept[index]))) {
    setKept(found);
    return { sorted: found, loading: described.status === "loading" };
  }
  return { sorted: kept, loading: described.status === "loading" };
}
