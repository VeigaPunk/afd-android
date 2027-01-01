"""Fetches the newest yt-dlp from PyPI into a folder of its own: update.py CURRENT_VERSION TARGET_DIR.

Prints the new version, or nothing when there is none that runs here."""
import hashlib, io, json, pathlib, re, sys, urllib.request, zipfile

current, target = sys.argv[1], pathlib.Path(sys.argv[2])


def get(url):
    with urllib.request.urlopen(url, timeout=30) as r:
        return r.read()


def number(version):
    return [int(n) for n in re.findall(r"\d+", version)]


def unpack(info):
    wheel = next(u for u in info["urls"] if u["packagetype"] == "bdist_wheel")
    data = get(wheel["url"])
    if hashlib.sha256(data).hexdigest() != wheel["digests"]["sha256"]:
        raise SystemExit("the download is damaged")
    name = info["info"]["name"].replace("-", "_")
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        z.extractall(target, [n for n in z.namelist() if n.startswith(name + "/")])


new = json.loads(get("https://pypi.org/pypi/yt-dlp/json"))
version, needs = new["info"]["version"], re.search(r">=\s*(\d+)\.(\d+)", new["info"]["requires_python"] or "")
if number(version) > number(current) and (not needs or sys.version_info[:2] >= (int(needs[1]), int(needs[2]))):
    unpack(new)
    ejs = next(m[1] for m in (re.match(r"yt-dlp-ejs==([\d.]+)", r) for r in new["info"]["requires_dist"]) if m)
    unpack(json.loads(get(f"https://pypi.org/pypi/yt-dlp-ejs/{ejs}/json")))
    (target / "VERSION").write_text(version)
    print(version)
