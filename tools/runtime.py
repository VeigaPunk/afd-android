#!/usr/bin/env python3.12
"""Puts Python, QuickJS and yt-dlp for one ABI into the app. Every download is pinned by checksum.

usage: python3.12 tools/runtime.py arm64-v8a|x86_64

It must run on Python 3.12, the version inside the app: the modules ship precompiled, so the phone does not have to.
"""
import hashlib, io, pathlib, py_compile, re, stat, sys, tempfile, urllib.request, zipfile

AAR = ("https://repo1.maven.org/maven2/io/github/junkfood02/youtubedl-android/library/0.18.1/library-0.18.1.aar",
       "579b5fb480892b1abc2b218c2089699d52759cc8d7ba256bf876453f0365faef")
YT_DLP = ("yt_dlp", "2026.12.12", "76b13e5485f34841bf10807be1103bb9d8e0551c0aef9aedbfd0e8eb69d9d974")
EJS = ("yt_dlp_ejs", "0.9.0", "26645e3c6ef8cf9fe1ecd99fbbc56c4e2571ee00d0e405bf042b8ceeed55659b")

# Parts of Python that yt-dlp never loads
DROP = re.compile(r"""
    ^usr/lib/(quickjs|engines-3|ossl-modules|pkgconfig|cmake|terminfo)/ | ^usr/(include|share|bin|var|tmp)/
  | ^usr/lib/lib(ncurses|curses|readline|history|form|menu|panel|tinfo|termcap|gdbm)\w*\.so
  | /python3\.12/(lib2to3|idlelib|tkinter|test|venv|ensurepip|curses|turtledemo|wsgiref|pydoc_data|__phello__|dbm|config-[^/]*)/
  | /lib-dynload/(_test|_xxtest|xx|_curses|readline|_gdbm|_dbm|_tkinter|_ctypes_test) | /__pycache__/ | \.(orig|a|pc|h)$
  | /site-packages/(pip|setuptools)(-[^/]*)?/ | /Cryptodome/SelfTest/ """, re.X)

root = pathlib.Path(__file__).resolve().parent.parent
build = root / "build"


def fetch(url, sha256):
    file = build / url.rsplit("/", 1)[1]
    if not file.exists():
        with urllib.request.urlopen(url, timeout=120) as r:
            file.write_bytes(r.read())
    data = file.read_bytes()
    if hashlib.sha256(data).hexdigest() != sha256:
        sys.exit(f"{file} does not match its checksum")
    return data


def wheel(name, version, sha256):
    import json
    with urllib.request.urlopen(f"https://pypi.org/pypi/{name}/{version}/json", timeout=60) as r:
        url = next(u["url"] for u in json.load(r)["urls"] if u["digests"]["sha256"] == sha256)
    return zipfile.ZipFile(io.BytesIO(fetch(url, sha256)))


def compiled(source, name):
    """Bytecode that is loaded in place of the source, without looking for it."""
    with tempfile.TemporaryDirectory() as d:
        src, out = pathlib.Path(d, "m.py"), pathlib.Path(d, "m.pyc")
        src.write_bytes(source)
        py_compile.compile(str(src), str(out), dfile=name, doraise=True, invalidation_mode=py_compile.PycInvalidationMode.UNCHECKED_HASH)
        return out.read_bytes()


class Pack:
    """A zip whose bytes depend only on what goes in."""
    def __init__(self, file):
        file.parent.mkdir(parents=True, exist_ok=True)
        self.zip, self.size = zipfile.ZipFile(file, "w", zipfile.ZIP_DEFLATED, compresslevel=9), 0

    def add(self, name, data):
        if name.endswith(".py"):
            name, data = name + "c", compiled(data, name)
        info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        self.zip.writestr(info, data, compresslevel=9)
        self.size += len(data)


def main(abi):
    if sys.version_info[:2] != (3, 12):
        sys.exit("run this with Python 3.12")
    build.mkdir(exist_ok=True)
    flavor = root / "app/src" / abi
    libs, assets = flavor / "jniLibs" / abi, flavor / "assets"
    libs.mkdir(parents=True, exist_ok=True)
    aar = zipfile.ZipFile(io.BytesIO(fetch(*AAR)))
    for lib in "libpython.so", "libqjs.so":
        (libs / lib).write_bytes(aar.read(f"jni/{abi}/{lib}"))

    python = zipfile.ZipFile(io.BytesIO(aar.read(f"jni/{abi}/libpython.zip.so")))
    pack, real, links = Pack(assets / "python.zip"), {}, {}
    for item in sorted(python.infolist(), key=lambda i: i.filename):
        if item.is_dir() or DROP.search(item.filename):
            continue
        if stat.S_ISLNK(item.external_attr >> 16):
            links[item.filename] = python.read(item).decode()
        else:
            real[item.filename] = python.read(item)
    for name, data in real.items():
        soname = re.search(r"/lib([^/]*?)\.so(\.\d+)+$", name)
        pack.add(name, data) if not soname else None
    # A library is looked up by one name only, so it is stored under that name and needs no link
    needed = set()
    for data in real.values():
        if data[:4] == b"\x7fELF":
            needed |= {m.decode() for m in re.findall(rb"lib[\w+.-]+\.so(?:\.\d+)*", data)}
    needed |= {m.decode() for m in re.findall(rb"lib[\w+.-]+\.so(?:\.\d+)*", aar.read(f"jni/{abi}/libpython.so"))}
    done = set(real) - {n for n in real if re.search(r"\.so(\.\d+)+$", n)}
    for name in [n for n in real if n not in done] + list(links):
        target, base = name, name.rsplit("/", 1)[1]
        for _ in range(5):
            if target in links:
                target = target.rsplit("/", 1)[0] + "/" + links[target]
        if base in needed and target in real and name not in done and not re.search(r"\.so\.\d+\.\d+\.\d+$", name):
            pack.add(name, real[target])
            done.add(name)
            print("  ", base)
    pack.zip.close()

    engine = Pack(assets / "engine.zip")
    for part in YT_DLP, EJS:
        w = wheel(*part)
        for name in sorted(w.namelist()):
            if not name.startswith(part[0] + "-") and not name.endswith("/") and ".data/" not in name:
                engine.add(name, w.read(name))
    engine.add("VERSION", YT_DLP[1].encode())
    engine.zip.close()
    for p, f in (pack, "python.zip"), (engine, "engine.zip"):
        print(f"{f}: {(assets / f).stat().st_size / 1e6:.1f} MB, {p.size / 1e6:.1f} MB unpacked")


main(sys.argv[1])
