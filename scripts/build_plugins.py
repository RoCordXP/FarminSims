#!/usr/bin/env python3
"""
Rebuilds both plugin jars from the vendored sources and refreshes everything the
web page embeds (data: URIs, source browser, file manifest).

    python3 scripts/build_plugins.py

Self-contained: it fetches a portable JDK 21 and the compile-time dependencies into
/tmp when they are missing, so it survives a wiped sandbox. WorldGuard 7 is not on
the Maven mirrors that are reachable, so WorldGuardKey is compiled against tiny
classpath-only stubs — they are stripped from the jar, the real WorldGuard resolves
at runtime.
"""
import base64
import json
import os
import pathlib
import shutil
import subprocess
import sys
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
TMP = pathlib.Path("/tmp")
JDK = TMP / "jdk"
DEPS = TMP / "deps"
OUT_SIM = TMP / "out" / "sim"
OUT_LIB = TMP / "out" / "lib"
STUBS = TMP / "stubs"

SIM_JAR = ROOT / "FarmingSimulator-1.1.0.jar"
LIB_JAR = ROOT / "FarmingLib-1.0.0.jar"


def sh(cmd, **kw):
    return subprocess.run(cmd, shell=True, capture_output=True, text=True, **kw)


def fetch(url, dest, timeout=240):
    r = sh(f"curl -fsSL --max-time {timeout} -o '{dest}' '{url}'")
    if r.returncode != 0:
        pathlib.Path(dest).unlink(missing_ok=True)
        return False
    return True


# ───────────────────────── toolchain ─────────────────────────

def ensure_jdk():
    if (JDK / "bin" / "javac").exists():
        return
    print("== fetching JDK 21 ==")
    tgz = TMP / "jdk.tgz"
    ok = fetch("https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse", tgz, 480) \
        or fetch("https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.5%2B11/"
                 "OpenJDK21U-jdk_x64_linux_hotspot_21.0.5_11.tar.gz", tgz, 480)
    if not ok:
        sys.exit("could not download a JDK")
    JDK.mkdir(parents=True, exist_ok=True)
    sh(f"tar xzf {tgz} -C {JDK} --strip-components=1")
    tgz.unlink(missing_ok=True)


def ensure_deps():
    DEPS.mkdir(parents=True, exist_ok=True)
    M = "https://repo1.maven.org/maven2"
    K = "net/kyori"
    wanted = {
        "adventure-api.jar": f"{M}/{K}/adventure-api/4.17.0/adventure-api-4.17.0.jar",
        "adventure-key.jar": f"{M}/{K}/adventure-key/4.17.0/adventure-key-4.17.0.jar",
        "minimessage.jar": f"{M}/{K}/adventure-text-minimessage/4.17.0/adventure-text-minimessage-4.17.0.jar",
        "adv-gson.jar": f"{M}/{K}/adventure-text-serializer-gson/4.17.0/adventure-text-serializer-gson-4.17.0.jar",
        "adv-json.jar": f"{M}/{K}/adventure-text-serializer-json/4.17.0/adventure-text-serializer-json-4.17.0.jar",
        "adv-legacy.jar": f"{M}/{K}/adventure-text-serializer-legacy/4.17.0/adventure-text-serializer-legacy-4.17.0.jar",
        "adv-plain.jar": f"{M}/{K}/adventure-text-serializer-plain/4.17.0/adventure-text-serializer-plain-4.17.0.jar",
        # Plugin#getComponentLogger() references these; needed to proxy Plugin in the logic check.
        "adv-logger-slf4j.jar": f"{M}/{K}/adventure-text-logger-slf4j/4.17.0/adventure-text-logger-slf4j-4.17.0.jar",
        "slf4j-api.jar": f"{M}/org/slf4j/slf4j-api/2.0.13/slf4j-api-2.0.13.jar",
        "log4j-api.jar": f"{M}/org/apache/logging/log4j/log4j-api/2.22.1/log4j-api-2.22.1.jar",
        "examination-api.jar": f"{M}/{K}/examination-api/1.3.0/examination-api-1.3.0.jar",
        "examination-string.jar": f"{M}/{K}/examination-string/1.3.0/examination-string-1.3.0.jar",
        "gson.jar": f"{M}/com/google/code/gson/gson/2.10.1/gson-2.10.1.jar",
        "joml.jar": f"{M}/org/joml/joml/1.10.5/joml-1.10.5.jar",
        "snakeyaml.jar": f"{M}/org/yaml/snakeyaml/2.2/snakeyaml-2.2.jar",
        "jb-annotations.jar": f"{M}/org/jetbrains/annotations/24.1.0/annotations-24.1.0.jar",
        "bungee-chat.jar": f"{M}/net/md-5/bungeecord-chat/1.20-R0.2/bungeecord-chat-1.20-R0.2.jar",
        "guava.jar": f"{M}/com/google/guava/guava/32.1.2-jre/guava-32.1.2-jre.jar",
        "placeholderapi.jar": "https://repo.extendedclip.com/releases/me/clip/placeholderapi/2.11.5/placeholderapi-2.11.5.jar",
        "vaultapi.jar": "https://jitpack.io/com/github/MilkBowl/VaultAPI/1.7/VaultAPI-1.7.jar",
        "worldedit.jar": "https://maven.enginehub.org/repo/com/sk89q/worldedit/worldedit-core/7.3.6/worldedit-core-7.3.6.jar",
        "worldedit-bukkit.jar": "https://maven.enginehub.org/repo/com/sk89q/worldedit/worldedit-bukkit/7.3.6/worldedit-bukkit-7.3.6.jar",
    }
    for name, url in wanted.items():
        dest = DEPS / name
        if dest.exists() and dest.stat().st_size > 0:
            continue
        if not fetch(url, dest, 180):
            print("  FAILED", name)

    paper = DEPS / "paper-api.jar"
    if not (paper.exists() and paper.stat().st_size > 0):
        base = "https://repo.papermc.io/repository/maven-public/io/papermc/paper/paper-api/1.21.4-R0.1-SNAPSHOT"
        listing = sh(f"curl -fsSL --max-time 60 '{base}/maven-metadata.xml'").stdout
        import re
        ts = re.search(r"<timestamp>([^<]+)", listing)
        bn = re.search(r"<buildNumber>([^<]+)", listing)
        if ts and bn:
            fetch(f"{base}/paper-api-1.21.4-R0.1-{ts.group(1)}-{bn.group(1)}.jar", paper, 300)
    if not (paper.exists() and paper.stat().st_size > 0):
        sys.exit("paper-api.jar missing")
    print("deps:", len(list(DEPS.glob("*.jar"))))


# ───────────────────────── WorldGuard stubs ─────────────────────────

STUB_SOURCES = {
    "com/sk89q/worldguard/WorldGuard.java":
        "package com.sk89q.worldguard;\npublic final class WorldGuard {\n"
        " private static final WorldGuard I=new WorldGuard();\n public static WorldGuard getInstance(){return I;}\n"
        " public com.sk89q.worldguard.internal.platform.Platform getPlatform(){return null;}\n}\n",
    "com/sk89q/worldguard/internal/platform/Platform.java":
        "package com.sk89q.worldguard.internal.platform;\npublic interface Platform "
        "{ com.sk89q.worldguard.protection.regions.RegionContainer getRegionContainer(); }\n",
    "com/sk89q/worldguard/internal/platform/LocalPlayer.java":
        "package com.sk89q.worldguard.internal.platform;\npublic class LocalPlayer { }\n",
    "com/sk89q/worldguard/protection/ApplicableRegionSet.java":
        "package com.sk89q.worldguard.protection;\npublic class ApplicableRegionSet { public int size(){ return 0; } }\n",
    "com/sk89q/worldguard/protection/flags/StateFlag.java":
        "package com.sk89q.worldguard.protection.flags;\npublic class StateFlag { public enum State { ALLOW, DENY, ABSTAIN } }\n",
    "com/sk89q/worldguard/protection/flags/Flags.java":
        "package com.sk89q.worldguard.protection.flags;\npublic final class Flags { "
        "public static final StateFlag BUILD=new StateFlag(); public static final StateFlag PVP=new StateFlag(); }\n",
    "com/sk89q/worldguard/protection/regions/RegionContainer.java":
        "package com.sk89q.worldguard.protection.regions;\npublic class RegionContainer "
        "{ public RegionQuery createQuery(){ return null; } }\n",
    "com/sk89q/worldguard/protection/regions/RegionQuery.java":
        "package com.sk89q.worldguard.protection.regions;\npublic class RegionQuery {\n"
        " public com.sk89q.worldguard.protection.ApplicableRegionSet getApplicableRegions(com.sk89q.worldedit.util.Location l){ return null; }\n"
        " public com.sk89q.worldguard.protection.flags.StateFlag.State queryState(com.sk89q.worldedit.util.Location l, "
        "com.sk89q.worldguard.internal.platform.LocalPlayer p, com.sk89q.worldguard.protection.flags.StateFlag f){ return null; }\n}\n",
    "com/sk89q/worldguard/bukkit/WorldGuardPlugin.java":
        "package com.sk89q.worldguard.bukkit;\npublic class WorldGuardPlugin {\n"
        " public static WorldGuardPlugin inst(){ return null; }\n"
        " public com.sk89q.worldguard.internal.platform.LocalPlayer wrapPlayer(org.bukkit.entity.Player p){ return null; }\n}\n",
}


def write_stubs():
    shutil.rmtree(STUBS, ignore_errors=True)
    for rel, src in STUB_SOURCES.items():
        p = STUBS / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(src)


# ───────────────────────── compile + package ─────────────────────────

def compile_all():
    for d in (OUT_SIM, OUT_LIB):
        shutil.rmtree(d, ignore_errors=True)
        d.mkdir(parents=True, exist_ok=True)
    cp = ":".join(sorted(str(p) for p in DEPS.glob("*.jar")))
    javac = JDK / "bin" / "javac"

    lib_src = [str(p) for p in (ROOT / "FarmingLib/src/main/java").rglob("*.java")]
    (TMP / "lib.list").write_text("\n".join(lib_src))
    r = sh(f"{javac} -nowarn -encoding UTF-8 -cp '{cp}' -d {OUT_LIB} @{TMP / 'lib.list'}")
    nlib = sum(1 for _ in OUT_LIB.rglob("*.class"))
    print(f"FarmingLib   rc={r.returncode} classes={nlib}")
    if r.returncode:
        print(r.stderr[:5000])
        sys.exit(3)

    sim_src = [str(p) for p in (ROOT / "FarmingSim/src").rglob("*.java")]
    (TMP / "sim.list").write_text("\n".join(sim_src))
    r = sh(f"{javac} -nowarn -encoding UTF-8 -cp '{cp}:{OUT_LIB}:{STUBS}' -d {OUT_SIM} @{TMP / 'sim.list'}")
    nsim = sum(1 for _ in OUT_SIM.rglob("*.class"))
    print(f"FarmingSim   rc={r.returncode} classes={nsim}")
    if r.returncode:
        print("\n".join(r.stderr.splitlines()[:60]))
        sys.exit(4)
    # javac pulled the stubs in implicitly: they must never ship.
    shutil.rmtree(OUT_SIM / "com" / "sk89q", ignore_errors=True)


def logic_check():
    """Compiles every scripts/tests/*.java against the fresh classes and runs LogicCheck + ResourceCheck."""
    tests = sorted((ROOT / "scripts/tests").glob("*.java"))
    if not tests:
        return
    out = TMP / "out" / "test"
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True, exist_ok=True)
    cp = ":".join(sorted(str(p) for p in DEPS.glob("*.jar"))) + f":{OUT_LIB}:{OUT_SIM}"
    sources = " ".join(f"'{t}'" for t in tests)
    r = sh(f"{JDK / 'bin' / 'javac'} -nowarn -encoding UTF-8 -cp '{cp}' -d {out} {sources}")
    if r.returncode:
        print(r.stderr[:4000])
        sys.exit(5)
    for name, extra in (("LogicCheck", ""), ("TradeBalanceCheck", ""), ("ResourceCheck", f" {ROOT}")):
        r = sh(f"{JDK / 'bin' / 'java'} -cp '{cp}:{out}' {name}{extra}")
        print(r.stdout)
        if r.returncode:
            print(r.stderr[:4000])
            sys.exit(6)


def emit_layouts():
    """Runs LayoutDump so the page draws the very floor plans the GUI classes take their slots from."""
    out = TMP / "out" / "test"
    if not (out / "LayoutDump.class").exists():
        return
    cp = ":".join(sorted(str(p) for p in DEPS.glob("*.jar"))) + f":{OUT_LIB}:{OUT_SIM}:{out}"
    r = sh(f"{JDK / 'bin' / 'java'} -cp '{cp}' LayoutDump")
    if r.returncode or "GUI_LAYOUTS" not in r.stdout:
        print(r.stderr[:3000])
        sys.exit(7)
    (ROOT / "src" / "gui-layouts.ts").write_text(r.stdout, encoding="utf-8")
    print("web: gui-layouts.ts written from PetGuiLayout")


def build_jar(out, classdir, resdir):
    out.unlink(missing_ok=True)
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nCreated-By: javac 21\n\n")
        n = 0
        for p in sorted(pathlib.Path(classdir).rglob("*.class")):
            z.write(p, str(p.relative_to(classdir)))
            n += 1
        ymls = sorted(pathlib.Path(resdir).glob("*.yml"))
        for p in ymls:
            z.write(p, p.name)
    return n, [p.name for p in ymls]


def data_uri(path):
    raw = pathlib.Path(path).read_bytes()
    return "data:application/java-archive;base64," + base64.b64encode(raw).decode(), len(raw)


# ───────────────────────── web artefacts ─────────────────────────

def emit_web(sc, sy, lc, ly):
    su, sn = data_uri(SIM_JAR)
    lu, ln = data_uri(LIB_JAR)
    (ROOT / "src/downloads.ts").write_text(
        'export type Artifact = { id: string; title: string; file: string; bytes: number; note: string; href: string; };\n\n'
        '/** Generated by scripts/build_plugins.py: real jars, inlined as data:application/java-archive. */\n'
        'export const ARTIFACTS: Artifact[] = [\n'
        f'  {{ id: "sim", title: "FarmingSimulator", file: "{SIM_JAR.name}", bytes: {sn},\n'
        f'    note: "{sc} classes · {" ".join(sorted(sy))}", href: "{su}" }},\n'
        f'  {{ id: "lib", title: "FarmingLib", file: "{LIB_JAR.name}", bytes: {ln},\n'
        f'    note: "{lc} classes · {" ".join(sorted(ly))} · scheduler adapters + LeaderboardEngine", href: "{lu}" }},\n'
        '];\n'
    )

    code, tree = {}, []
    for top in ("FarmingSim", "FarmingLib"):
        for p in sorted((ROOT / top).rglob("*")):
            if not p.is_file():
                continue
            rel = str(p.relative_to(ROOT))
            tree.append((rel, p.stat().st_size))
            if p.suffix in (".java", ".yml", ".xml", ".json"):
                code[rel] = p.read_text(encoding="utf-8", errors="replace")

    (ROOT / "src/source-code.ts").write_text(
        "/** Every vendored source file, embedded so the browser needs no server. */\n"
        "export const SOURCE_CODE: Record<string, string> = "
        + json.dumps(code, ensure_ascii=False) + ";\n",
        encoding="utf-8",
    )
    rows = ",\n".join(f'  {{ path: "{r}", bytes: {s} }}' for r, s in tree)
    (ROOT / "src/source-tree.ts").write_text(
        "export type SourceFile = { path: string; bytes: number };\n"
        f"export const SOURCE_FILES: SourceFile[] = [\n{rows}\n];\n"
        f"export const SOURCE_COUNT = {len(tree)};\n"
    )
    print(f"web: downloads.ts={(ROOT / 'src/downloads.ts').stat().st_size}B "
          f"source-code.ts={(ROOT / 'src/source-code.ts').stat().st_size}B files={len(tree)}")


def verify(path):
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        ok = z.testzip() is None
    print(f"{path.name}: {path.stat().st_size} B | crc_ok={ok} | classes={sum(n.endswith('.class') for n in names)} "
          f"| plugin.yml={'plugin.yml' in names} | worldguard_stubs={sum('sk89q' in n for n in names)}")


def main():
    ensure_jdk()
    ensure_deps()
    write_stubs()
    compile_all()
    logic_check()
    emit_layouts()
    sc, sy = build_jar(SIM_JAR, OUT_SIM, ROOT / "FarmingSim/src/resources")
    lc, ly = build_jar(LIB_JAR, OUT_LIB, ROOT / "FarmingLib/src/main/resources")
    verify(SIM_JAR)
    verify(LIB_JAR)
    emit_web(sc, sy, lc, ly)


if __name__ == "__main__":
    main()
