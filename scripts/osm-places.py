#!/usr/bin/env python3
"""TASK-021 FR-T021-4 · Sinh tệp địa điểm (TASK-020 §5) từ danh sách CSV của SPIKE-013.

Cách chạy (từ gốc repo):
    python -X utf8 scripts/osm-places.py specs/afp-backend/spikes/SPIKE-013/osm-ha-noi-30.csv data/places/ha_noi.json

- sourceRef = osm:<loại>/<id>; tên ưu tiên name_vi, không có thì name.
- website https (không có tham số theo dõi) ⇒ providerUrl; khác ⇒ bỏ.
- opening_hours chỉ nhận dạng đơn giản: "Mo-Fr 08:00-17:00; Sa,Su 09:00-12:00,14:00-17:00" hoặc chỉ dải giờ
  (áp mọi ngày). Ngày không được nêu ⇒ đóng cửa. Dạng khác (PH, off, sunrise, tháng…) ⇒ để thiếu.
- Không sinh nhãn, giá, thời lượng (nhập tay theo ADR-E04).
Dữ liệu © OpenStreetMap contributors, giấy phép ODbL.
"""
import csv
import json
import re
import sys
from urllib.parse import urlsplit, parse_qsl

DESTINATION = "ha_noi"
# Khung nội thành của SPIKE-013 (overpass-ha-noi.ql)
BOUNDS = {"minLat": 20.99, "minLng": 105.78, "maxLat": 21.08, "maxLng": 105.89}
# Mốc bản trích Geofabrik của SPIKE-013
EXTRACT_AT = "2026-12-01T20:58:13Z"
SOURCE = {"name": "OpenStreetMap", "updatedAt": EXTRACT_AT}

TYPES = {"tham quan": "attraction", "ăn uống": "dining", "lưu trú": "lodging"}
DAYS = ["Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"]
TIME = r"(?:[01]\d|2[0-3]):[0-5]\d"
RANGE = re.compile(rf"^({TIME})-({TIME})$")
DAY_TOKEN = re.compile(r"^(Mo|Tu|We|Th|Fr|Sa|Su)(?:-(Mo|Tu|We|Th|Fr|Sa|Su))?$")


def parse_days(spec):
    days = set()
    for token in spec.split(","):
        m = DAY_TOKEN.match(token.strip())
        if not m:
            return None
        a = DAYS.index(m.group(1))
        b = DAYS.index(m.group(2)) if m.group(2) else a
        if b < a:
            return None
        days.update(range(a, b + 1))
    return days


def parse_ranges(spec):
    out = []
    for token in spec.split(","):
        m = RANGE.match(token.strip())
        if not m or m.group(1) == m.group(2):
            return None
        out.append({"open": m.group(1), "close": m.group(2)})
    return out


def opening_hours(value):
    """Trả weekly (7 ngày) hoặc None nếu không nhận dạng được."""
    value = (value or "").strip()
    if not value:
        return None
    week = {d: None for d in range(7)}
    for rule in value.split(";"):
        rule = rule.strip()
        if not rule:
            continue
        parts = rule.split(" ", 1)
        if len(parts) == 1:
            days, ranges = set(range(7)), parse_ranges(parts[0])
        else:
            days, ranges = parse_days(parts[0]), parse_ranges(parts[1])
        if days is None or ranges is None:
            return None
        for d in days:
            if week[d] is not None:
                return None  # cùng một ngày nêu hai lần: không đoán
            week[d] = ranges
    weekly = []
    for d in range(7):
        periods = week[d]
        weekly.append({"dayOfWeek": d + 1, "isClosed": periods is None, "periods": periods or []})
    return weekly


def provider_url(value):
    value = (value or "").strip()
    if not value:
        return None
    u = urlsplit(value)
    if u.scheme != "https" or not u.netloc:
        return None
    if any(k.lower().startswith(("utm_", "aff")) for k, _ in parse_qsl(u.query)):
        return None
    return value


def place(row):
    name = (row["name_vi"] or row["name"]).strip()
    p = {
        "sourceRef": f"osm:{row['osm_type']}/{row['osm_id']}",
        "type": TYPES[row["group"]],
        "name": name,
        "coordinates": {"lat": float(row["lat"]), "lng": float(row["lng"])},
        "interestTags": [],
        "source": dict(SOURCE),
    }
    weekly = opening_hours(row["opening_hours"])
    if weekly is not None:
        p["openingHours"] = {"weekly": weekly, "source": dict(SOURCE)}
    url = provider_url(row["website"])
    if url is not None:
        p["providerUrl"] = url
    return p


def main(src, dst):
    with open(src, encoding="utf-8", newline="") as f:
        places = [place(row) for row in csv.DictReader(f)]
    doc = {"destination": DESTINATION, "bounds": BOUNDS, "places": places}
    with open(dst, "w", encoding="utf-8", newline="\n") as f:
        json.dump(doc, f, ensure_ascii=False, indent=2)
        f.write("\n")
    with_hours = sum(1 for p in places if "openingHours" in p)
    print(f"{dst}: {len(places)} địa điểm, {with_hours} có giờ mở cửa")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("cách dùng: osm-places.py <csv SPIKE-013> <tệp json ra>")
    main(sys.argv[1], sys.argv[2])
