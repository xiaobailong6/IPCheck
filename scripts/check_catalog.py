"""Validate the packaged One IP catalogs without contacting any providers."""
import json
from pathlib import Path
from urllib.parse import urlsplit

assets = Path(__file__).resolve().parents[1] / "app/src/main/assets"


def catalog(name, expected, key):
    items = json.loads((assets / (name + ".json")).read_text(encoding="utf-8"))
    assert len(items) == len({row[key] for row in items}) == expected, name
    for row in items:
        assert row["name"].strip(), row
        for field in ("page", "url", "icon"):
            if field in row:
                url = urlsplit(row[field])
                assert url.scheme == "https" and url.hostname and not url.username, row
    print(name, len(items))
    return items


services = catalog("services", 44, "id")
assert set("9 4 10 5 0 19 15 1".split()) <= {s["id"] for s in services}
targets = catalog("targets", 66, "name")
assert {r["cc"] for r in targets} == set("gl cn jp us ai crypto streaming ecommerce".split())
sites = catalog("home-sites", 51, "name")
for row in sites:
    method = row["method"]
    assert method in {"cftrace", "netease", "bytedance", "ip-json", "ip-text", "unsupported"}
    if method in {"cftrace", "unsupported"}:
        assert row["domain"] and "/" not in row["domain"]
    elif method != "netease":
        assert row["url"]
scenarios = catalog("scenarios", 65, "name")
assert {r["group"] for r in scenarios} == set(
    "ai commerce social crypto streaming gaming remote api hosting search domestic communication".split()
)
for row in targets + scenarios:
    assert row["url"]
land = (assets / "land.txt").read_text(encoding="utf-8").splitlines()
assert land
for line in land:
    points = line.strip().split(" ")
    assert len(points) >= 3
    for pt in points:
        x, y = map(int, pt.split(","))
        assert -1800 <= x <= 1800 and -900 <= y <= 900
print("Land polygons", len(land))

# The dialog content and adaptive icon must ship with the app.
from collections import Counter
import xml.etree.ElementTree as ET

faq = catalog("faq", 16, "name")
assert Counter(r["group"] for r in faq) == {"whois": 6, "dns": 4, "rtc": 6}
fields = catalog("field-help", 12, "name")
assert all(row.get("note") and row.get("noteEn") for row in faq + fields)
res = assets.parent / "res"
assert (res / "drawable-nodpi/ipcheck.png").read_bytes().startswith(b"\x89PNG\r\n\x1a\n")
assert ET.parse(res / "mipmap-anydpi-v26/ic_launcher.xml").getroot().tag == "adaptive-icon"
assert (res / "drawable/icon_foreground.xml").exists()
