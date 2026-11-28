#!/usr/bin/env python3
"""Genera core/data/src/main/assets/regions_it.json dai confini regionali ISTAT.

Fonte: openpolis/geojson-italy, geojson/limits_IT_regions.geojson (ISTAT, vintage 2026-01-01),
licenza CC BY 4.0 (Openpolis, dati ISTAT). Uso:
    python3 tools/build_regions.py limits_IT_regions.geojson core/data/src/main/assets/regions_it.json

Semplificazione Douglas-Peucker a ~300 m e coordinate a 4 decimali (~11 m): da 2.7 MB a poche
decine di KB, più che sufficiente per dire "questo punto è in Lazio".
Ogni regione porta il codice EMMA_ID usato da MeteoAlarm per l'Italia.
"""
import json, math, sys

# MeteoAlarm Italia (feeds-italy, 2026-11-28): areaDesc → EMMA_ID. Chiave = codice ISTAT regione.
EMMA = {
    1: ("Piemonte", "IT005"), 2: ("Valle d'Aosta", "IT004"), 3: ("Lombardia", "IT003"),
    4: ("Trentino Alto Adige", "IT002"), 5: ("Veneto", "IT006"), 6: ("Friuli Venezia Giulia", "IT020"),
    7: ("Liguria", "IT007"), 8: ("Emilia e Romagna", "IT008"), 9: ("Toscana", "IT009"),
    10: ("Umbria", "IT010"), 11: ("Marche", "IT011"), 12: ("Lazio", "IT012"), 13: ("Abruzzo", "IT013"),
    14: ("Molise", "IT014"), 15: ("Campania", "IT016"), 16: ("Puglia", "IT015"), 17: ("Basilicata", "IT017"),
    18: ("Calabria", "IT001"), 19: ("Sicilia", "IT018"), 20: ("Sardegna", "IT019"),
}
TOL_DEG = 0.003  # ~300 m

def dp(points, tol):
    """Douglas-Peucker iterativo: tiene i punti che si scostano dalla corda più di tol."""
    if len(points) < 3:
        return points
    keep = [False] * len(points); keep[0] = keep[-1] = True
    stack = [(0, len(points) - 1)]
    while stack:
        a, b = stack.pop()
        (x1, y1), (x2, y2) = points[a], points[b]
        dx, dy = x2 - x1, y2 - y1
        norm = math.hypot(dx, dy)
        best, idx = 0.0, -1
        for i in range(a + 1, b):
            x0, y0 = points[i]
            # Corda degenere (anello chiuso: primo punto = ultimo) → distanza dal punto, non dalla retta.
            d = abs(dy * x0 - dx * y0 + x2 * y1 - y2 * x1) / norm if norm > 0 else math.hypot(x0 - x1, y0 - y1)
            if d > best:
                best, idx = d, i
        if best > tol and idx > 0:
            keep[idx] = True
            stack += [(a, idx), (idx, b)]
    return [p for p, k in zip(points, keep) if k]

src, dst = sys.argv[1], sys.argv[2]
out = []
for f in json.load(open(src))["features"]:
    code = f["properties"]["reg_istat_code_num"]
    name, emma = EMMA[code]
    g = f["geometry"]
    polys = [g["coordinates"]] if g["type"] == "Polygon" else g["coordinates"]
    rings = []
    for poly in polys:
        for ring in poly[:1]:  # solo il contorno esterno (le regioni italiane non hanno buchi rilevanti)
            s = dp(ring, TOL_DEG)
            if len(s) >= 4:
                rings.append([round(v, 4) for p in s for v in (p[1], p[0])])  # lat, lon appiattiti
    out.append({"name": name, "istat": code, "emma": emma, "rings": rings})
json.dump({"source": "ISTAT 2026 via openpolis/geojson-italy, CC BY 4.0", "regions": out},
          open(dst, "w"), separators=(",", ":"))
print(dst, sum(len(r) for x in out for r in x["rings"]) // 2, "vertices")
