# Copyright (c) 2026 Splatgames.de Software and Contributors
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#
# Prints the map contract of a game as the Glazz2D module's contract.json: run with the folder of the game's
# contract28.py as its argument, python3 -I dump-contract.py <tools folder>. It reads the contract and writes JSON;
# it changes nothing.
import json, sys
sys.path.insert(0, sys.argv[1])
import contract28 as C
def v(t, x): return C.fmtv(t, x)
def props(ps): return [{"name": n, "type": t} for n, t, *_ in ps]
out = {
    "map": [{"name": n, "type": t, "value": v(t, x)} for n, t, x, *_ in C.MAP],
    "mapOptional": [{"name": n, "type": t} for n, t, *_ in C.MAP_OPTIONAL],
    "groups": [{"layer": g, "name": n, "type": t, "value": v(t, x)} for g, n, t, x, *_ in C.GROUPS],
    "ambient": [{"name": n, "type": t, "value": v(t, x)} for n, t, x, *_ in C.AMBIENT],
    "critterKeys": {b: list(k) for b, k in C.CRITTER_KEYS.items()},
    "resident": list(C.RESIDENT),
    "critterTypes": {k: d[0] for k, d in C.CRITTER_DOC.items()},
    "lights": {k: {"shape": s, "required": props(ps)} for k, (s, _, ps) in C.OBJECTS.items()},
    "steamRules": {k: d[0] for k, d in C.STEAM_RULE_DOC.items()},
    "steamSources": list(C.STEAM_SOURCES),
    "steamShape": {k: list(s) for k, s in C.STEAM_SHAPE.items()},
    "forage": {k: {"shape": s, "required": props(ps)} for k, (s, _, ps) in C.FORAGE.items()},
    "forageSeasons": list(C.FORAGE_SEASONS),
    "ambientPoints": {k: props(ps) for k, ps in C.AMBIENT_POINTS.items()},
    "ambientOptional": {k: props(ps) for k, ps in C.AMBIENT_OPTIONAL.items()},
    "critterZone": {"kind": C.CRITTER_ZONE[0], "shape": C.CRITTER_ZONE[1], "required": props(C.CRITTER_ZONE[3])},
    "critterGrounds": list(C.CRITTER_GROUNDS),
    "critterSprites": list(C.CRITTER_SPRITES),
    "activity": {"kind": C.ACTIVITY[0], "shape": C.ACTIVITY[1], "required": props(C.ACTIVITY[3])},
    "activityOptional": props(C.ACTIVITY_OPTIONAL),
    "activityModes": list(C.ACTIVITY_MODES),
}
sys.stdout.write(json.dumps(out, indent=1, ensure_ascii=False) + "\n")
