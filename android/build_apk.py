#!/usr/bin/env python3
"""بناء APK سيل يدويًا بأدوات SDK الرسمية، دون Gradle:
aapt2 (موارد) -> javac -> d8 (dex) -> zipalign. التوقيع خطوة منفصلة خارج الصندوق.
الاستعمال: build_apk.py <abi> <out-dir>
البيئة: JAVA_HOME وANDROID_HOME مطلوبان. التبعيات في deps/ ببصمات SHA256SUMS.txt.
"""
import io, os, re, shutil, subprocess, sys, zipfile
from pathlib import Path

# كل بايت بقيمته (جرد 0.3.0): أرشيفات ثابتة ووحدات اختبار لا تُحمَّل أبدًا داخل حزم المحركات
DEAD = re.compile(r"(libquickjs\.a|libOpenCL\.(a|la)|lib-dynload/_.*test.*\.so|"
                  r"python3\.12/(lib2to3/|pydoc\.py|doctest\.py|pdb\.py|test/))")

def pruned_so(data: bytes) -> bytes:
    """إن كان .so حزمة ZIP متداخلة (محركات youtubedl-android) احذف الميت وأعد ضغطها deflate-9."""
    if data[:2] != b"PK":
        return data
    src = zipfile.ZipFile(io.BytesIO(data))
    out = io.BytesIO()
    removed = 0
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for i in src.infolist():
            if DEAD.search(i.filename):
                removed += i.compress_size
                continue
            z.writestr(i.filename, src.read(i.filename))
    print(f"pruned nested zip: removed {removed} compressed bytes, {len(data)} -> {out.tell()}")
    return out.getvalue()

ROOT = Path(__file__).resolve().parent
ABI = sys.argv[1]
OUT = Path(sys.argv[2]).resolve()
JAVA = Path(os.environ.get("JAVA_HOME", "/home/hatch/workspace/tools/jdk17")) / "bin"
SDK = Path(os.environ.get("ANDROID_HOME", "/home/hatch/workspace/android-toolchain/sdk"))
BT = sorted((SDK / "build-tools").iterdir())[-1]
ANDROID_JAR = sorted((SDK / "platforms").iterdir())[-1] / "android.jar"
WORK = OUT / f"work-{ABI}"

def run(cmd):
    print("+", " ".join(str(c) for c in cmd), flush=True)
    env = dict(os.environ)
    jhome = JAVA.parent
    env["JAVA_HOME"] = str(jhome)
    env["LD_LIBRARY_PATH"] = f"{jhome}/lib:{jhome}/lib/server:{BT}/lib64"
    env["PATH"] = f"{JAVA}:/usr/bin:/bin"
    subprocess.run([str(c) for c in cmd], check=True, env=env)

def main():
    if WORK.exists():
        shutil.rmtree(WORK)
    WORK.mkdir(parents=True)
    OUT.mkdir(parents=True, exist_ok=True)
    deps = ROOT / "deps"
    aars = ["library-0.18.1.aar", "ffmpeg-0.18.1.aar", "aria2c-0.18.1.aar", "common-0.18.1.aar"]
    jars = [deps / n for n in [
        "kotlin-stdlib-1.7.22.jar", "kotlin-stdlib-jdk7-1.7.22.jar", "kotlin-stdlib-jdk8-1.7.22.jar",
        "annotations-13.0.jar", "jackson-core-2.11.1.jar", "jackson-databind-2.11.1.jar",
        "jackson-annotations-2.11.1.jar", "commons-io-2.5.jar", "commons-compress-1.12.jar"]]
    aar_dirs = []
    for aar in aars:
        d = WORK / "aar" / aar.replace(".aar", "")
        d.mkdir(parents=True)
        with zipfile.ZipFile(deps / aar) as z:
            z.extractall(d)
        aar_dirs.append(d)
        jars.append(d / "classes.jar")

    # 1) موارد
    flats = []
    res_dirs = [d / "res" for d in aar_dirs if (d / "res").exists()] + [ROOT / "app/src/main/res"]
    for i, res in enumerate(res_dirs):
        flat_dir = WORK / f"res{i}"
        flat_dir.mkdir()
        run([BT / "aapt2", "compile", "--dir", res, "-o", flat_dir])
        is_app = res == ROOT / "app/src/main/res"
        # قيم app_name في المكتبات متعارضة وغير مرجعية في الشيفرة؛ تُستبعد ويبقى raw/ytdlp
        flats.extend(f for f in sorted(flat_dir.glob("*.flat"))
                     if is_app or not f.name.startswith("values_"))
    gen = WORK / "gen"
    gen.mkdir()
    unsigned = WORK / "unsigned.apk"
    extra_pkgs = "com.yausername.youtubedl_android:com.yausername.ffmpeg:com.yausername.aria2c:com.yausername.common"
    run([BT / "aapt2", "link", "-o", unsigned, "-I", ANDROID_JAR,
         "--manifest", ROOT / "app/src/main/AndroidManifest.xml",
         "--java", gen, "--extra-packages", extra_pkgs,
         "--auto-add-overlay",
         "--min-sdk-version", "29", "--target-sdk-version", "35",
         "--version-code", "61", "--version-name", "0.6.1"] + flats)

    # 2) شيفرة
    classes = WORK / "classes"
    classes.mkdir()
    sources = sorted((ROOT / "app/src/main/java").rglob("*.java")) + sorted(gen.rglob("*.java"))
    cp = ":".join([str(ANDROID_JAR)] + [str(j) for j in jars])
    run([JAVA / "javac", "-encoding", "UTF-8", "-source", "17", "-target", "17",
         "-cp", cp, "-d", classes] + sources)
    app_jar = WORK / "app-classes.jar"
    with zipfile.ZipFile(app_jar, "w") as z:
        for f in sorted(classes.rglob("*.class")):
            z.write(f, f.relative_to(classes))

    # 3) dex
    dex = WORK / "dex"
    dex.mkdir()
    run([BT / "d8", "--release", "--min-api", "29", "--lib", ANDROID_JAR,
         "--output", dex, app_jar] + jars)

    # 4) تجميع: dex + مكتبات أصلية للمعمارية المطلوبة فقط
    aligned_in = WORK / "packed.apk"
    shutil.copy(unsigned, aligned_in)
    # .so مضغوطة deflate لا stored: extractNativeLibs=true يستخرجها عند التثبيت،
    # فالتخزين الخام كان حشوًا مقاسًا 2.57MB في جرد 0.3.0
    with zipfile.ZipFile(aligned_in, "a", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for dexfile in sorted(dex.glob("*.dex")):
            z.write(dexfile, dexfile.name, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
        for d in aar_dirs:
            jni = d / "jni" / ABI
            if jni.exists():
                for so in sorted(jni.glob("*.so")):
                    z.writestr(f"lib/{ABI}/{so.name}", pruned_so(so.read_bytes()),
                               compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    final = OUT / f"sayl-0.6.1-{ABI}-unsigned.apk"
    run([BT / "zipalign", "-f", "4", aligned_in, final])
    print("BUILT", final, final.stat().st_size)

if __name__ == "__main__":
    main()
