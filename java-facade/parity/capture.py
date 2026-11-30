#!/usr/bin/env python3
"""Capture status, content type and normalized JSON body of the facade's public endpoints.

Usage: capture.py --base-url http://localhost:18090 --out parity/baseline
Volatile values (lastUpdated, disk space figures) are replaced by their JSON type."""
import argparse
import json
import os
import urllib.error
import urllib.request

REQUESTS = [
    "/api/v1/policies/POL-00000001",
    "/api/v1/policies/POL-00000001/coverages",
    "/api/v1/policies/POL-00000002",
    "/api/v1/policies/POL-00000002/coverages",
    "/api/v1/policies/POL-00000003",
    "/api/v1/policies/POL-00000003/coverages",
    "/api/v1/policies/POL-99999999",
    "/api/v1/policies/POL-99999999/coverages",
    "/api/v1/policies/POL-00000001/",
    "/api/v1/policies/POL-00000001.json",
    "/api/v1/policies/POL-00000001/coverages.json",
    "/api/v1/policies/POL-99999999.json",
    "/manage/health",
    "/manage/health.json",
]
# Recorded by status only: shows what the management surface exposes.
EXPOSURE = ["/manage/env", "/manage/beans", "/manage/info", "/manage/metrics", "/swagger-ui.html"]
VOLATILE = {"lastUpdated", "total", "free"}


def jtype(v):
    return {bool: "boolean", int: "number", float: "number", str: "string",
            list: "array", dict: "object", type(None): "null"}[type(v)]


def mask(v, key=None):
    if isinstance(v, dict):
        return {k: mask(x, k) for k, x in v.items()}
    if isinstance(v, list):
        return [mask(x) for x in v]
    return f"<{jtype(v)}>" if key in VOLATILE else v


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """Record a 3xx as-is so a redirect never passes for a direct response."""

    def redirect_request(self, *args, **kwargs):
        return None


OPENER = urllib.request.build_opener(NoRedirect)


def fetch(base, path):
    req = urllib.request.Request(base + path)
    try:
        with OPENER.open(req, timeout=15) as r:
            status, ctype, raw = r.status, r.headers.get("Content-Type"), r.read().decode()
    except urllib.error.HTTPError as e:
        status, ctype, raw = e.code, e.headers.get("Content-Type"), e.read().decode()
    try:
        body = mask(json.loads(raw)) if raw else None
    except ValueError:
        body = {"<non-json>": raw[:200]}
    return {"status": status, "contentType": ctype, "body": body}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base-url", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    result = {f"GET {p}": fetch(a.base_url, p) for p in REQUESTS}
    result.update({f"GET {p} (status only)": {"status": fetch(a.base_url, p)["status"]} for p in EXPOSURE})
    with open(os.path.join(a.out, "responses.json"), "w") as fh:
        json.dump(result, fh, indent=2, sort_keys=True)
        fh.write("\n")
    for k, v in result.items():
        print(f"{v['status']}  {k}  ({v.get('contentType', '-')})")


if __name__ == "__main__":
    main()
