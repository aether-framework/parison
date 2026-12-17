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
 * Custom properties, read only: names and values, members of classes and items of lists indented below them.
 *
 * @packageDocumentation
 */

import type { ReactElement, ReactNode } from "react";

import type { PropertyJson } from "../../model/head.ts";
import { cssColor } from "../../model/objects.ts";

/**
 * Shows a property's value: a swatch with the color for colors, the text otherwise.
 *
 * @param props - the property
 * @returns the value
 */
function Value({ property }: { readonly property: PropertyJson }): ReactNode {
  if (property.type === "color" && property.value !== "") {
    return (
      <span className="inline-flex items-center gap-1.5">
        <span aria-hidden className="size-3 rounded-[3px] border border-border" style={{ background: cssColor(property.value) }} />
        <span className="figures">{property.value}</span>
      </span>
    );
  }
  const numeric = property.type === "int" || property.type === "float" || property.type === "object";
  return <span className={numeric ? "figures" : "break-words"}>{property.value}</span>;
}

/**
 * Lists custom properties.
 *
 * @param props - the properties, the words when there are none, and the depth of a nested list
 * @returns the list
 */
export function PropertyList(props: { readonly properties: readonly PropertyJson[]; readonly empty: string; readonly depth?: number }): ReactElement {
  const depth = props.depth ?? 0;
  if (props.properties.length === 0) {
    return depth === 0 ? <p className="text-caption text-text-secondary">{props.empty}</p> : <></>;
  }
  return (
    <dl className="flex flex-col gap-1" style={depth === 0 ? undefined : { paddingInlineStart: 12 }}>
      {props.properties.map((property, index) => (
        <div key={`${property.name}-${String(index)}`} className="flex flex-col">
          <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] gap-2 text-ui">
            <dt className="min-w-0 truncate text-text-secondary" title={property.propertyType === "" ? property.name : `${property.name} (${property.propertyType})`}>
              {property.name === "" ? `${String(index + 1)}.` : property.name}
            </dt>
            <dd className="min-w-0 text-foreground">
              {property.members.length > 0 || property.items.length > 0 ? <span className="text-caption text-text-secondary">{property.propertyType}</span> : <Value property={property} />}
            </dd>
          </div>
          {property.members.length > 0 ? <PropertyList properties={property.members} empty={props.empty} depth={depth + 1} /> : null}
          {property.items.length > 0 ? <PropertyList properties={property.items} empty={props.empty} depth={depth + 1} /> : null}
        </div>
      ))}
    </dl>
  );
}
