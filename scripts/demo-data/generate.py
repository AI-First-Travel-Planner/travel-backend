"""Sinh load.sql từ content.py và data/places. Cùng đầu vào thì ra đúng một tệp như nhau.

Chạy: python scripts/demo-data/generate.py
"""
import base64
import hashlib
import json
import math
import random
from datetime import date, datetime, time, timedelta, timezone
from pathlib import Path

import content as C

HERE = Path(__file__).resolve().parent
PLACES = HERE.parents[1] / "data" / "places"
VN = timezone(timedelta(hours=7))
END = datetime(2026, 12, 30, 20, 0, tzinfo=VN)  # không dòng nào muộn hơn mốc này
PREFIX = "0190da7a"
DEST = {"ha_noi": 1, "da_nang": 2, "hoi_an": 3, "da_lat": 4, "tp_hcm": 5, "vung_tau": 6}
KIND = {k: i for i, k in enumerate(
    "account trip shared_trip itinerary day activity leg check_in media comment review".split(), 1)}
rnd = random.Random(20261231)
counters = {}


def uid(kind, n=None):
    if n is None:
        n = counters[kind] = counters.get(kind, 0) + 1
    return f"{PREFIX}-0000-7000-8{KIND[kind]:03d}-{n:012d}"


def dest_id(code):
    return f"01900000-0000-7000-8000-{DEST[code]:012d}"


def q(v):
    if v is None:
        return "NULL"
    if isinstance(v, bool):
        return "true" if v else "false"
    if isinstance(v, (int, float)):
        return str(v)
    if isinstance(v, Raw):
        return v.sql
    if isinstance(v, datetime):
        return f"'{v.astimezone(timezone.utc):%Y-%m-%dT%H:%M:%SZ}'"
    if isinstance(v, (date, time)):
        return f"'{v.isoformat()}'"
    if isinstance(v, list):
        return "'{" + ",".join(v) + "}'"
    return "'" + str(v).replace("'", "''") + "'"


class Raw:
    def __init__(self, sql):
        self.sql = sql


def place(ref):
    used_refs.add(ref)
    return Raw(f"pg_temp.p('{ref}')")


used_refs = set()
tables = {}  # tên bảng → (cột, khoá trùng thì bỏ qua, dòng)


def add(table, conflict, **row):
    cols, _, rows = tables.setdefault(table, (list(row), conflict, []))
    assert cols == list(row), table
    rows.append(row)


def at(day, lo, hi):
    return datetime.combine(day, time(0), VN) + timedelta(seconds=rnd.randrange(lo * 3600, hi * 3600))


def between(a, b):
    """Thời điểm trong (a, b), dồn về phía a, tránh 0–6 giờ sáng."""
    span = (b - a).total_seconds()
    assert span > 60, (a, b)
    for _ in range(60):
        t = a + timedelta(seconds=60 + (span - 60) * rnd.random() ** 3)
        if 6 <= t.astimezone(VN).hour < 24:
            return t
    return t


# ---------- nơi ----------
P = {}
for code in DEST:
    for p in json.loads((PLACES / f"{code}.json").read_text(encoding="utf-8"))["places"]:
        P[p["sourceRef"]] = p | {"dest": code}
# Nơi đang có ảnh kèm giấy phép trong place_photo; load.sql kiểm lại trên CSDL thật
PHOTO = set((HERE / "places-with-photo.txt").read_text(encoding="utf-8").split())


def minutes(p):
    return (p.get("visitDuration") or {}).get("minutes")


def price(p):
    return (p.get("price") or {}).get("amountVnd")


def mins(s):
    return int(s[:2]) * 60 + int(s[3:])


def periods(p, day):
    """None: chưa biết giờ. Danh sách khoảng phút mở cửa của ngày đó."""
    hours = p.get("openingHours")
    if not hours:
        return None
    if day.isoformat() in (hours.get("closedDates") or []):
        return []
    out = []
    for w in hours.get("weekly") or []:
        if w["dayOfWeek"] == day.isoweekday() and not w["isClosed"]:
            for x in w["periods"]:
                a, b = mins(x["open"]), mins(x["close"])
                out.append((a, b if b > a else b + 1440))
    return out


def open_for(p, day, a, b):
    ps = periods(p, day)
    return ps is None or any(x <= a and b <= y for x, y in ps)


def km(a, b):
    a, b = a["coordinates"], b["coordinates"]
    la, lb = math.radians(a["lat"]), math.radians(b["lat"])
    h = math.sin((lb - la) / 2) ** 2 + math.cos(la) * math.cos(lb) * math.sin(
        math.radians(b["lng"] - a["lng"]) / 2) ** 2
    return 12742 * math.asin(math.sqrt(h))


def travel(a, b):
    return 10 + math.ceil(km(a, b) * 1.4 / 22 * 60)


def r15(m):
    return math.ceil(m / 15) * 15


def plan_day(pool, day, start, want):
    """Xếp một ngày: gần nhau, trong giờ mở cửa, chừa 11:45–13:00 ăn trưa, xong trước 17:30."""
    for _ in range(400):
        rest = list(pool)
        rnd.shuffle(rest)
        rest.sort(key=lambda p: p["sourceRef"] not in PHOTO)
        first = rest[rnd.randrange(min(8, len(rest)))]
        out, cursor, cur = [], start, None
        cand = [first] + sorted((p for p in rest if p is not first), key=lambda p: km(first, p))
        for p in cand:
            if len(out) == want:
                break
            if cur and km(cur, p) > 9:
                continue
            a = r15(cursor + (travel(cur, p) if cur else 0))
            b = a + minutes(p)
            if a < 13 * 60 and b > 11 * 60 + 45:
                a = 13 * 60
                b = a + minutes(p)
            if b > 17 * 60 + 30 or not open_for(p, day, a, b):
                continue
            out.append((p, a, b))
            cursor, cur = b, p
        if len(out) >= min(want, 2):
            return out
    raise SystemExit(f"không xếp được ngày {day}")


def check_day(acts, day, start):
    """Cùng các luật cứng của PlanValidator (khung 08:00–21:00, chồng giờ, thời lượng, giờ mở cửa) và đủ giờ đi lại."""
    assert acts
    for i, (p, a, b) in enumerate(acts):
        assert p["type"] == "attraction" and minutes(p) == b - a > 0
        assert 480 <= start <= a < b <= 1260 and open_for(p, day, a, b), (p["name"], day, a, b)
        if i:
            assert a - acts[i - 1][2] >= travel(acts[i - 1][0], p)


def hhmm(m):
    return time(m // 60, m % 60)


# ---------- người ----------
people = []
for n, (name, username, bio, public, joined, activity) in enumerate(C.USERS, 1):
    t = at(date.fromisoformat(joined), 8, 22)
    a = dict(n=n, id=uid("account", n), name=name, joined=t, activity=activity, public=public)
    people.append(a)
    add("account", "id", id=a["id"], firebase_uid=f"mau-demo-{n:04d}", email=f"mau{n:02d}@example.com",
        email_verification="verified", sign_in_methods=["google"], display_name=name, created_at=t, updated_at=t)
    note = "Tài khoản mẫu."
    add("community_profile", "account_id", account_id=a["id"], username=username,
        bio=f"{bio} {note}" if bio else note, profile_visibility="public" if public else "private",
        created_at=t + timedelta(minutes=4), updated_at=t + timedelta(minutes=4))
by_n = {a["n"]: a for a in people}

follows = set()
for a in people:
    for b in people:
        if a is not b and rnd.random() < (0.05 + 0.13 * b["activity"]) * (0.55 + 0.1 * a["activity"]) \
                and b["public"]:
            follows.add((a["n"], b["n"]))
            add("community_follow", "follower_id, followee_id", follower_id=a["id"], followee_id=b["id"],
                created_at=between(max(a["joined"], b["joined"]) + timedelta(hours=1), END))

# ---------- chuyến đi, lịch, chia sẻ ----------
posts = []
visited = set()
for owner_n, stops, start, travelers, mode, inter, interests, level, shared, dates, cost, caption in C.TRIPS:
    o = by_n[owner_n]
    first = date.fromisoformat(start)
    days = sum(d for _, d in stops)
    shared_at = at(date.fromisoformat(shared), 18, 22)
    created = min(datetime.combine(first, time(9), VN) - timedelta(days=rnd.randrange(6, 15)),
                  shared_at - timedelta(days=2))
    created = max(created, o["joined"] + timedelta(hours=1))
    trip = uid("trip")
    itinerary = uid("itinerary")
    selected = created + timedelta(minutes=7)
    lodging, day_rows, total = [], [], 0
    used, k = set(), 0
    for si, (code, n_days) in enumerate(stops):
        here = [p for p in P.values() if p["dest"] == code and p.get("coordinates")]
        sights = [p for p in here if p["type"] == "attraction" and minutes(p) and minutes(p) <= 150]
        eats = [p for p in here if p["type"] == "dining" and price(p) and p.get("diningCategory") != "cafe"]
        cafes = [p for p in here if p["type"] == "dining" and price(p) and p.get("diningCategory") == "cafe"]
        beds = sorted((p for p in here if p["type"] == "lodging" and price(p)), key=lambda p: (price(p), p["name"]))[:3]
        lodging.append((code, [p["sourceRef"] for p in beds]))
        total += price(beds[0]) * math.ceil(travelers / 2) * n_days
        for di in range(n_days):
            k += 1
            day = first + timedelta(days=k - 1)
            travel_day = si > 0 and di == 0
            begin = 13 * 60 if travel_day else rnd.choice([480, 495, 510, 525, 540])
            pool = [p for p in sights if p["sourceRef"] not in used]
            acts = plan_day(pool, day, begin, 2 if travel_day else rnd.choice([3, 3, 4]))
            check_day(acts, day, begin)
            used |= {p["sourceRef"] for p, _, _ in acts}
            day_id = uid("day")
            meals = []
            for meal, a in (("lunch", 720), ("dinner", 1110)):
                ok = [p for p in eats if open_for(p, day, a, a + 60) and p["sourceRef"] not in used]
                ok = ok or [p for p in eats if open_for(p, day, a, a + 60)]
                pick = rnd.sample(ok, min(2, len(ok)))
                if pick:
                    used.add(pick[0]["sourceRef"])
                    total += price(pick[0]) * travelers
                meals += [(meal, i + 1, i == 0, p["sourceRef"]) for i, p in enumerate(pick)]
            pick = rnd.sample([p for p in cafes if open_for(p, day, 900, 960)], 1) if cafes else []
            meals += [("cafe", i + 1, True, p["sourceRef"]) for i, p in enumerate(pick)]
            day_rows.append((day_id, day, k, code, travel_day, meals, acts, stops[si - 1][0] if travel_day else None))
            total += sum((price(p) or 0) for p, _, _ in acts) * travelers
    budget = math.ceil(total * 1.35 / 500_000) * 500_000
    add("trip", "id", id=trip, account_id=o["id"], version=1, start_date=first, end_date=first + timedelta(days=days - 1),
        budget_vnd=budget, traveler_count=travelers, interests=interests, preferred_transport=mode,
        intercity_transport=inter, timezone="Asia/Ho_Chi_Minh", created_at=created, updated_at=selected)
    for i, (code, _) in enumerate(stops, 1):
        add("trip_destination", "trip_id, position", trip_id=trip, position=i, destination_id=dest_id(code))
    add("itinerary", "id", id=itinerary, trip_id=trip, version=1, source_option_kind="valid", source_option_id=itinerary,
        timezone="Asia/Ho_Chi_Minh", unscheduled_suggestions="[]",
        lodging_options=Raw("jsonb_build_array(" + ", ".join(
            f"pg_temp.stay('{dest_id(c)}', ARRAY[{', '.join(q(r) for r in refs)}])" for c, refs in lodging) + ")"),
        selected_at=selected, updated_at=selected)
    for _, refs in lodging:
        used_refs.update(refs)
    for day_id, day, idx, code, travel_day, meals, acts, came_from in day_rows:
        used_refs.update(m[3] for m in meals)
        add("itinerary_day", "id", id=day_id, itinerary_id=itinerary, day_date=day, day_index=idx,
            destination_id=dest_id(code), is_intercity_travel_day=travel_day,
            dining_options=Raw("jsonb_build_array(" + ", ".join(
                f"pg_temp.meal('{m}', {r}, {q(s)}, '{ref}')" for m, r, s, ref in meals) + ")"))
        if travel_day:
            add("mau_intercity", None, id=uid("leg"), day_id=day_id, from_destination_id=dest_id(came_from),
                to_destination_id=dest_id(code), transport_mode=inter)
        previous = None
        for p, a, b in acts:
            act = uid("activity")
            add("itinerary_activity", "id", id=act, day_id=day_id, place_id=place(p["sourceRef"]), start_time=hhmm(a),
                end_time=hhmm(b), is_pinned=False, is_manually_edited=False, created_at=selected, updated_at=selected)
            if previous:
                add("itinerary_leg", "id", id=uid("leg"), day_id=day_id, scope="intracity", from_activity_id=previous,
                    to_activity_id=act, from_destination_id=dest_id(code), to_destination_id=dest_id(code),
                    transport_mode=mode, source="Chưa có dữ liệu tuyến", is_estimate=True, route_status="unavailable")
            previous = act
            if day < END.date():
                visited.add((owner_n, p["sourceRef"], day))
    if level:
        sid = uid("shared_trip")
        token = base64.urlsafe_b64encode(hashlib.sha256(f"mau-demo-{sid}".encode()).digest()).decode().rstrip("=")
        add("community_shared_trip", "id", id=sid, trip_id=trip, owner_id=o["id"], level=level, link_token=token,
            show_dates=dates, show_cost=cost, caption=caption, published_at=shared_at if level == "public" else None,
            content_updated_at=shared_at, created_at=shared_at, updated_at=shared_at)
        if level == "public":
            posts.append(dict(id=sid, kind="shared_trip_id", owner=owner_n, at=shared_at, vis="public",
                              pull=1.0 + 0.25 * o["activity"]))

# ---------- check-in ----------
for i, (ref, owner_n, day, vis, story) in enumerate(C.CHECK_INS, 1):
    o, p, d = by_n[owner_n], P[ref], date.fromisoformat(day)
    assert p["type"] == "attraction" and ref in PHOTO, ref
    t = at(d + timedelta(days=rnd.choice([0, 0, 0, 1])), 17, 22)
    assert o["joined"] < t < END, (ref, t)
    cid = uid("check_in", i)
    add("mau_check_in", None, id=cid, n=i, owner_id=o["id"], place_id=place(ref), story=story,
        visibility=vis, visited_on=d, created_at=t)
    visited.add((owner_n, ref, d))
    posts.append(dict(id=cid, kind="check_in_id", owner=owner_n, at=t, vis=vis, pull=0.7 + 0.2 * o["activity"]))


# ---------- tương tác ----------
def audience(post):
    out = [a for a in people if a["n"] != post["owner"] and a["joined"] < END - timedelta(days=1)]
    if post["vis"] == "followers":
        out = [a for a in out if (a["n"], post["owner"]) in follows]
    return out


likes_of = {}
usage = {}
for post in posts:
    for a in audience(post):
        chance = min(0.92, 0.11 * a["activity"] * post["pull"] + (0.12 if (a["n"], post["owner"]) in follows else 0))
        since = max(post["at"], a["joined"]) + timedelta(minutes=5)
        if rnd.random() < chance and since < END - timedelta(minutes=10):
            likes_of.setdefault(post["id"], set()).add(a["n"])
            add("community_post_like", "post_id, account_id", shared_trip_id=post["id"] if post["kind"] == "shared_trip_id" else None,
                check_in_id=post["id"] if post["kind"] == "check_in_id" else None, account_id=a["id"],
                created_at=between(since, END))
    bank = C.TRIP_COMMENTS if post["kind"] == "shared_trip_id" else C.CHECK_IN_COMMENTS
    want = rnd.choice([3, 4, 5, 6]) if post["kind"] == "shared_trip_id" else rnd.choice([0, 1, 1, 2, 2, 3])
    who = [a for a in audience(post) if a["n"] in likes_of.get(post["id"], ())]
    rnd.shuffle(who)
    lines = sorted(range(len(bank)), key=lambda j: (usage.get((post["kind"], j), 0), rnd.random()))
    for a, j in zip(who[:want], lines):
        usage[(post["kind"], j)] = usage.get((post["kind"], j), 0) + 1
        text, answer = bank[j]
        t = between(max(post["at"], a["joined"]) + timedelta(minutes=20), END - timedelta(hours=2))
        rows = [(a, text, None, t)]
        if answer:
            rows.append((by_n[post["owner"]], answer, "root", between(t, min(END - timedelta(minutes=30), t + timedelta(days=1)))))
        root = None
        for author, text, parent, when in rows:
            c = uid("comment")
            add("community_comment", "id", id=c, shared_trip_id=post["id"] if post["kind"] == "shared_trip_id" else None,
                check_in_id=post["id"] if post["kind"] == "check_in_id" else None, author_id=author["id"],
                parent_comment_id=root if parent else None, content=text, created_at=when)
            root = root or c
            for b in audience(post) + [by_n[post["owner"]]]:
                if b is not author and rnd.random() < 0.025 * b["activity"] and max(when, b["joined"]) < END - timedelta(minutes=5):
                    add("community_comment_like", "comment_id, account_id", comment_id=c, account_id=b["id"],
                        created_at=between(max(when, b["joined"]), END))
    for a in who:
        if rnd.random() < 0.22:
            table = "community_saved_trip" if post["kind"] == "shared_trip_id" else "community_saved_check_in"
            col = "shared_trip_id" if post["kind"] == "shared_trip_id" else "check_in_id"
            add(table, f"account_id, {col}", account_id=a["id"], **{col: post["id"]},
                saved_at=between(max(post["at"], a["joined"]) + timedelta(minutes=6), END))

# ---------- đánh giá, địa điểm đã lưu ----------
sights = sorted((p for p in P.values() if p["type"] == "attraction" and p["sourceRef"] in PHOTO
                 and p.get("category") in C.REVIEWS), key=lambda p: p["sourceRef"])
wanted = {}
for n, ref, day in sorted(visited, key=str):
    if ref in PHOTO and rnd.random() < 0.6:
        wanted.setdefault((n, ref), day)
for p in sights:
    for a in people:
        if rnd.random() < 0.022 * a["activity"] and (a["n"], p["sourceRef"]) not in wanted:
            lo = a["joined"].astimezone(VN).date() + timedelta(days=1)
            span = (END.date() - lo).days - 2
            if span > 1:
                wanted[(a["n"], p["sourceRef"])] = lo + timedelta(days=rnd.randrange(span))
bank_use = {}
for (n, ref), day in sorted(wanted.items(), key=lambda x: (x[1], x[0])):
    p = P[ref]
    if p.get("category") not in C.REVIEWS:
        continue
    here = bank_use.setdefault(ref, set())
    bank = [r for r in C.REVIEWS[p["category"]] if r not in here]
    if not bank:
        continue
    stars, text = rnd.choice(bank)
    here.add((stars, text))
    base = max(datetime.combine(day, time(19), VN), by_n[n]["joined"] + timedelta(hours=1))
    if base > END - timedelta(hours=3):
        continue
    t = between(base, min(END, base + timedelta(days=4)))
    add("community_review", "id", id=uid("review"), account_id=by_n[n]["id"], place_id=place(ref), stars=stars,
        content=text if rnd.random() < 0.7 else None, created_at=t, updated_at=t)
for a in people:
    for p in rnd.sample(sights, 2 + 2 * a["activity"]):
        if a["joined"] < END - timedelta(days=1):
            add("community_saved_place", "account_id, place_id", account_id=a["id"], place_id=place(p["sourceRef"]),
                saved_at=between(a["joined"] + timedelta(hours=1), END))


# ---------- ghi tệp ----------
def insert(table, into=None, before="INSERT INTO"):
    cols, conflict, rows = tables[table]
    head = f"{before} {into or table} ({', '.join(cols)}) VALUES\n"
    tail = f"\nON CONFLICT ({conflict}) DO NOTHING;\n" if conflict else ";\n"
    return head + ",\n".join("(" + ", ".join(q(r[c]) for c in cols) + ")" for r in rows) + tail


parts = [(HERE / "load-header.sql").read_text(encoding="utf-8")]
parts.append("INSERT INTO mau_can (source_ref) VALUES\n" + ",\n".join(f"({q(r)})" for r in sorted(used_refs)) + ";\n")
parts.append((HERE / "load-helpers.sql").read_text(encoding="utf-8"))
for t in ["account", "community_profile", "community_follow", "trip", "trip_destination", "itinerary", "itinerary_day",
          "itinerary_activity", "itinerary_leg"]:
    parts.append(insert(t))
parts.append(insert("mau_intercity"))
parts.append(insert("community_shared_trip"))
parts.append(insert("mau_check_in"))
parts.append((HERE / "load-check-ins.sql").read_text(encoding="utf-8"))
for t in ["community_post_like", "community_comment", "community_comment_like", "community_saved_trip",
          "community_saved_check_in", "community_saved_place", "community_review"]:
    parts.append(insert(t))
parts.append((HERE / "load-footer.sql").read_text(encoding="utf-8"))
(HERE / "load.sql").write_text("\n".join(parts), encoding="utf-8", newline="\n")
for t, (_, _, rows) in tables.items():
    print(f"{t}: {len(rows)}")
print("nơi dùng:", len(used_refs))
