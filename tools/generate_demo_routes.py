#!/usr/bin/env python3
"""Build the bundled Shanghai demo snapshot.

Road geometry and turn instructions come from the public OSRM demo server
(OpenStreetMap data). Durations and traffic ranges are a deliberately fixed
"what-if" snapshot so the app can demonstrate manual route switching even
without a routing API key or network connection. They are NOT live data.

Usage:
    python tools/generate_demo_routes.py
"""
from __future__ import annotations

import json
import re
import time
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "app" / "src" / "main" / "assets" / "demo_shanghai.json"

OSRM = "https://router.project-osrm.org/route/v1/driving/"
USER_AGENT = "FFmap-demo-builder/1.0"
ORIGIN = (121.4567, 31.2595)          # 共和新路 / 中山北路
DESTINATION = (121.48793, 31.18618)   # 世博源 / 周家渡路
DETOUR_VIAS = [(121.4650, 31.2290), (121.4746, 31.2062)]

EXPRESSWAY_RE = re.compile(r"高速|高架|快速路|快速干道|中环路|外环路|绕城")


def get_json(url: str):
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=45) as response:
        return json.load(response)


def fetch(coords, alternatives=False):
    parts = ";".join(f"{lng:.6f},{lat:.6f}" for lng, lat in coords)
    query = {
        "overview": "full",
        "geometries": "geojson",
        "steps": "true",
        "continue_straight": "false",
    }
    if alternatives:
        query["alternatives"] = "3"
    url = OSRM + parts + "?" + urllib.parse.urlencode(query)
    data = get_json(url)
    if data.get("code") != "Ok":
        raise RuntimeError(f"OSRM error: {data}")
    return data["routes"]


def instruction_for(step):
    man = step.get("maneuver") or {}
    kind = man.get("type", "")
    modifier = man.get("modifier", "")
    name = (step.get("name") or "").strip()
    target = name if name else "前方道路"
    direction = {
        "left": "左转",
        "right": "右转",
        "slight left": "向左前方",
        "slight right": "向右前方",
        "sharp left": "向左后方",
        "sharp right": "向右后方",
        "straight": "直行",
        "uturn": "掉头",
    }.get(modifier, "")
    if kind == "depart":
        text = f"从{name}出发" if name else "出发"
    elif kind == "arrive":
        text = "到达目的地"
    elif kind in ("on ramp",):
        side = {"left": "靠左", "right": "靠右"}.get(modifier, "")
        text = f"{side}驶入匝道"
    elif kind in ("off ramp",):
        side = {"left": "靠左", "right": "靠右"}.get(modifier, "")
        text = f"{side}驶出匝道"
    elif kind == "merge":
        text = f"汇入{target}"
    elif kind == "fork":
        side = {"left": "靠左", "right": "靠右"}.get(modifier, "")
        text = (side or "沿当前道路") + "行驶" + (f"进入{name}" if name else "")
    elif kind == "roundabout":
        text = f"进入环岛，从{name}驶出" if name else "进入环岛"
    elif kind in ("exit roundabout", "roundabout turn"):
        text = f"从环岛驶出，进入{target}"
    elif kind == "end of road":
        text = f"{direction or '转弯'}进入{target}"
    elif kind == "new name":
        text = f"继续直行进入{target}"
    elif kind == "continue":
        if modifier == "uturn":
            text = f"掉头，沿{target}行驶"
        else:
            text = f"沿{target}继续行驶"
    elif kind == "turn":
        text = f"{direction or '转弯'}进入{target}"
    else:
        text = f"沿{target}行驶"
    if kind in ("arrive", "depart"):
        action = kind
    else:
        action = direction or kind.replace(" ", "_")
    return text, action, modifier or None


def feature_expressway(step):
    name = step.get("name") or ""
    ref = step.get("ref") or ""
    return bool(EXPRESSWAY_RE.search(name) or EXPRESSWAY_RE.search(ref))


def convert_route(route, route_id, title, duration_s, traffic_lights, ranges):
    steps = []
    all_steps = []
    for leg in route["legs"]:
        all_steps.extend(leg.get("steps") or [])
    last_index = len(all_steps) - 1
    total_distance = float(route["distance"])
    for index, step in enumerate(all_steps):
        kind = (step.get("maneuver") or {}).get("type", "")
        distance = float(step.get("distance") or 0)
        # OSRM breaks a route at every intermediate waypoint and emits an
        # arrive/depart pair. Keep only the real first departure and final arrival.
        if kind == "depart" and index != 0:
            continue
        if kind == "arrive" and index != last_index:
            continue
        if kind != "arrive" and distance <= 0.5:
            continue
        text, action, modifier = instruction_for(step)
        if kind == "arrive":
            # Explicit final-arrival step is useful for the next-turn banner.
            distance = max(distance, 1.0)
        steps.append({
            "instruction": text,
            "road": step.get("name") or "",
            "distance_m": int(round(distance)),
            "duration_s": int(round(duration_s * distance / max(total_distance, 1.0))),
            "action": action,
            "modifier": modifier,
            "expressway": feature_expressway(step),
        })
    coords = route["geometry"]["coordinates"]
    return {
        "id": route_id,
        "title": title,
        "provider": "DEMO",
        "route_key": route_id,
        "duration_s": int(duration_s),
        "distance_m": int(round(total_distance)),
        "distance_google_note": "OSRM distance is used; duration is a fixed demo snapshot.",
        "toll_yuan": 0,
        "traffic_lights": traffic_lights,
        "traffic_ranges": [{"from": a, "to": b, "status": s} for a, b, s in ranges],
        "path": [[round(lat, 6), round(lng, 6)] for lng, lat in coords],
        "steps": steps,
        "source_note": "演示数据：道路几何来自 OpenStreetMap / OSRM，时间为固定快照。",
    }


def main():
    direct = fetch([ORIGIN, DESTINATION], alternatives=True)
    time.sleep(1.1)  # be polite to the public OSRM demo server
    detour = fetch([ORIGIN, *DETOUR_VIAS, DESTINATION])
    time.sleep(1.1)

    express, surface = direct[0], direct[1]
    # Prefer the route that actually uses the elevated road for the direct option.
    if not any(feature_expressway(s) for leg in express["legs"] for s in leg["steps"]):
        express, surface = surface, express

    routes = [
        convert_route(
            express,
            "demo_express",
            "南北高架直达",
            duration_s=28 * 60,
            traffic_lights=0,
            ranges=[
                (0.00, 0.18, "smooth"),
                (0.18, 0.30, "slow"),
                (0.45, 0.62, "congested"),
                (0.62, 0.68, "severe"),
                (0.68, 1.00, "smooth"),
            ],
        ),
        convert_route(
            detour[0],
            "demo_detour",
            "提前下高架 · 走地面",
            duration_s=23 * 60,
            traffic_lights=9,
            ranges=[
                (0.00, 0.12, "smooth"),
                (0.12, 0.20, "slow"),
                (0.40, 0.48, "slow"),
                (0.48, 0.55, "congested"),
                (0.55, 1.00, "smooth"),
            ],
        ),
        convert_route(
            surface,
            "demo_surface",
            "西藏路地面备选",
            duration_s=25 * 60,
            traffic_lights=14,
            ranges=[
                (0.00, 0.08, "slow"),
                (0.22, 0.30, "congested"),
                (0.30, 0.35, "slow"),
                (0.60, 0.68, "slow"),
                (0.68, 1.00, "smooth"),
            ],
        ),
    ]

    payload = {
        "scenario": "上海 · 南北高架避堵示例",
        "description": (
            "固定演示快照：高架直达在延安东路立交附近拥堵；提前在威海路下高架，"
            "经成都北路、重庆南路、西藏南路隧道前往世博源。"
        ),
        "generated_at": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
        "geometry_source": "OSRM demo server / OpenStreetMap contributors",
        "data_note": (
            "演示数据：道路几何来自 OpenStreetMap / OSRM；用时与拥堵分布为固定示例值，"
            "并非实时路况，也不能替代真实导航。"
        ),
        "origin": {"name": "共和新路 · 中山北路", "lat": ORIGIN[1], "lng": ORIGIN[0]},
        "destination": {"name": "世博源 · 周家渡路", "lat": DESTINATION[1], "lng": DESTINATION[0]},
        "routes": routes,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Wrote {OUT}")
    for route in routes:
        print(f"  {route['id']}: {route['distance_m']} m, {route['duration_s']} s, "
              f"{len(route['path'])} points, {len(route['steps'])} steps")


if __name__ == "__main__":
    main()
