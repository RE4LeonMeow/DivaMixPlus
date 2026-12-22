"""Use the nx2android bundled Python to package the private host and DivaMix+ in one APK."""
import hashlib
import json
import re
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

src = Path(__file__).resolve().parents[1]
tools = src / ".toolchain"
engine = tools / "nx2android-v0.5.0/nx2android/nxnative/dm"
settings = tools / "nx2android-settings/nx2android"
android = tools / "sdk/platforms/android-35/android.jar"
bt = tools / "sdk/build-tools/34.0.0"
jdk = tools / "jdk-17"
pack = src.parent / "roms/nx2android-1.0.6"
stock = pack / "HatsuneMikuProjectDivaMegaMix.apk"
target = src.parent / "DivaMixPlus-1.01.apk"
if "--preview" in sys.argv:
    target = tools / "DivaMixPlus-preview.apk"
app = src / "app/src/main"
game_id = "01001CC00FA1A000"
work = src.parent / "roms" / (game_id + "_build")

# Explicit inventory for this build. Never recursively package arbitrary files
# from a developer's assets, title directory, or upstream APK.
ui_files = """icons/world_star-0.png icons/directory_open_file_mydocs-1.png logoname.png caution.png background.png button.png controls.css controls.html controls.js
desktop.css desktop.js index.html MSW98UI-Bold.ttf MSW98UI-Regular.ttf
plugin.css plugin.html plugin.js icons/cd_drive.png icons/directory_control_panel.png
icons/display_properties.png icons/joystick.png icons/phone.png icons/logs.png icons/msg_error.png
icons/connected_world.png icons/youtube.png icons/twitter.png icons/twitch.png
icons/msg_information.png icons/ko-fi.png icons/discord.png icons/github.png icons/miku.png""".split()
host_files = """assets/overlay/theme.tsv assets/overlay/tablet.png assets/overlay/phone.png
assets/font/ui.bin assets/font/LICENSES/ark-pixel/OFL.txt assets/font/LICENSES/cubic-11/OFL.txt
assets/font/LICENSES/galmuri/LICENSE.txt assets/font/OFL.txt""".split()
support_hashes = {
    "shaders.dmsv": "36764ef7aad4e11e53c2881b3dadee399a3ae42f9bc7b9262804a18179c5be0e",
    # nx2android's generated stand-in for the controller icon font.
    "nintendo_ext.ttf": "35c0bcc127b0cbbfb445b3c19b675a5ac5e1a8470c4129c42969803a43ba4d2b",
}

def run(*args):
    env = dict(os.environ, JAVA_HOME=str(jdk))
    subprocess.run([str(x) for x in args], check=True, env=env)

def patch_startup_movies():
    fs = engine / "host/hle_fs.c"
    code = fs.read_text(encoding="utf-8")
    begin = "/* DivaMix+ startup movies */\n"
    end = "/* End DivaMix+ startup movies */\n"
    section = begin + (src / "trial/startup_movies.inc").read_text(encoding="utf-8") + "\n" + end
    if begin in code:
        start = code.index(begin)
        stop = code.index(end, start) + len(end)
        updated = code[:start] + section + code[stop:]
    else:
        updated = code
        replacements = [
            ('HLE_FORCE("_ZN2nn2fs8OpenFileEP', section),
            ("    g_fmode[fd] = (uint8_t)mode;", "    diva_audio_tag[fd] = mode == MODE_READ ? diva_find_audio_tag(fd, path, st.st_size) : 0;\n"),
            ("    *out = got;\n    if (g_fslog)", "    diva_movie_read(h, off, buf, got);\n"),
        ]
        for anchor, prefix in replacements:
            if updated.count(anchor) != 1:
                raise RuntimeError("Unexpected nx2android filesystem revision")
            updated = updated.replace(anchor, prefix + anchor)
    if updated != code:
        fs.write_text(updated, encoding="utf-8", newline="\n")

def build_runtime():
    # Vulkan 1.1 exposes host query reset under EXT. An instance trampoline for
    # the 1.2 core command can exist even when the device cannot dispatch it.
    core = engine / "android/gfx_vk_core.c"
    anchor = "    VK_DEV_FNS(VK_LOADD)\n"
    fix = """    if (!v12 && V.has_hqreset) {
        vkResetQueryPool = (PFN_vkResetQueryPool)vkGetDeviceProcAddr(V.dev, "vkResetQueryPoolEXT");
        V.has_hqreset = vkResetQueryPool != NULL;
    }
"""
    code = core.read_text(encoding="utf-8")
    if fix not in code:
        if code.count(anchor) != 1: raise RuntimeError("Unexpected nx2android Vulkan loader revision")
        core.write_text(code.replace(anchor,anchor+fix),encoding="utf-8",newline="\n")
    patch_startup_movies()
    sys.path.insert(0, str(src / "tools"))
    from mali_present import configure
    configure(engine / "android")
    from diva_controls import configure_controls
    configure_controls(engine / "android")
    from diva_render import configure_renderer
    configure_renderer(engine)
    from diva_plugin import configure_plugin
    configure_plugin(engine)
    movie = engine / "host/hle_movie.c"
    code = movie.read_text(encoding="utf-8")
    default = "d->nout = audio ? na : MD_NOUT_VIDEO;"
    limited = 'd->nout = audio ? na : (d->type == MD_TYPE_AVC && getenv("DIVAMIX_AVC_FOUR_SLOTS") ? 4 : MD_NOUT_VIDEO);'
    if limited not in code:
        if code.count(default) != 1:
            raise RuntimeError("Unexpected nx2android movie decoder revision")
        movie.write_text(code.replace(default, limited), encoding="utf-8", newline="\n")
    env = dict(os.environ,DM_GAMES_DIR=str(work / "profile"),DM_GAMES_FIRST="1")
    subprocess.run([sys.executable,str(engine / "android/build.py"),"--game",game_id,"--lib","--release","--adrenotools",
                    "--ndk",str(settings / "toolchains/android-ndk-r27c"),"--out",str(work / "android/host"),
                    "--jobs","2"],check=True,env=env)

def check_branding():
    # Keep the release checks explicit. An intentional branding change needs review.
    sources = app / "java/org/megamix/launcher"
    pins = (sources / "Branding.java").read_text(encoding="utf-8")
    entries = dict(re.findall(r'\{"([^"]+)","([0-9a-f]{64})"\}', pins))
    if set(entries) != {"logoname.png","caution.png","index.html","desktop.css","desktop.js"}:
        raise ValueError("Check the launcher branding inventory")
    for name, digest in entries.items():
        if name not in ui_files or hashlib.sha256((app / "assets" / name).read_bytes()).hexdigest() != digest:
            raise ValueError(f"Review launcher asset and Branding.java pin before packaging: {name}")
    library = (sources / "Library.java").read_text(encoding="utf-8")
    urls = re.findall(r'"(https://[^"]+)"', library.split('String[] SOCIAL={',1)[1].split('}',1)[0])
    if len(urls)!=6 or hashlib.sha256('|'.join(urls).encode()).hexdigest() not in pins:
        raise ValueError("Review social destinations and Branding.java before packaging")

def build(tmp):
    check_branding()
    classes = tmp / "classes"
    classes.mkdir()
    recipe = tmp / "recipe"
    recipe.mkdir()
    package_dir = app / "java/org/megamix/launcher"
    run(jdk / "bin/javac.exe", "-encoding", "UTF-8", "-d", recipe,
        package_dir / "UpdateExeFs.java", package_dir / "NsoImage.java",
        package_dir / "ModuleRecipe.java", src / "tools/MakeModuleRecipe.java")
    data = pack / "HatsuneMikuProjectDivaMegaMix-data"
    run(jdk / "bin/java.exe", "-cp", recipe, "org.megamix.launcher.MakeModuleRecipe",
        work / "extract/v393216/ExeFS", data / "mods", recipe)
    run(jdk / "bin/java.exe", src / "tools/CompileAndroid.java", android,
        classes, *sorted((app / "java").rglob("*.java")))
    with zipfile.ZipFile(tmp / "classes.jar", "w") as jar:
        for file in classes.rglob("*.class"):
            jar.write(file, file.relative_to(classes).as_posix())
    run(bt / "d8.bat", "--min-api", "29", "--lib", android, "--output", tmp, tmp / "classes.jar")
    run(bt / "aapt2.exe", "compile", "--dir", app / "res", "-o", tmp / "res.zip")
    run(bt / "aapt2.exe", "link", "-I", android, "--manifest", src / "trial/AndroidManifest.xml",
        "-o", tmp / "resources.apk", tmp / "res.zip")
    clang = settings / "toolchains/android-ndk-r27c/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"
    zstd = engine / "third_party/zstd"
    run(clang, "--target=aarch64-linux-android29", "-O2", "-fPIC", "-shared", "-fvisibility=hidden",
        "-Wl,-z,max-page-size=16384", "-I", zstd, src / "trial/shader_zstd.c", zstd / "zstddeclib.c",
        "-o", tmp / "libdivashader.so")

    sys.path.insert(0,str(engine / "android/apk"))
    from apksign import build_zip, sign_v2
    files = {}
    with zipfile.ZipFile(tmp / "resources.apk") as res, zipfile.ZipFile(stock) as host:
        for name in ("AndroidManifest.xml", "resources.arsc", "res/drawable-nodpi-v4/divamix.png"):
            files[name] = res.read(name)
        for name in host_files:
            files[name] = host.read(name)
    files["classes.dex"] = (tmp / "classes.dex").read_bytes()
    # Keep driver ZIPs intact, including their upstream metadata. Do not glob
    # the user's folder or accidentally include unrelated native libraries.
    drivers = []
    for i, item in enumerate(json.loads((src / "trial/drivers.json").read_text()), 2):
        path = src.parent / "drivers" / item["file"]
        if not path.exists():
            continue
        blob = path.read_bytes()
        if hashlib.sha256(blob).hexdigest() != item["sha256"]:
            raise ValueError(f"Unexpected driver archive: {path.name}")
        with zipfile.ZipFile(path) as z:
            meta = json.loads(z.read("meta.json"))
            if meta["libraryName"] not in z.namelist() or z.testzip():
                raise ValueError(f"Incomplete driver: {path.name}")
            for lib in z.namelist():
                if lib == "meta.json":
                    continue
                with z.open(lib) as f:
                    hdr = f.read(20)
                if not lib.endswith(".so") or "/" in lib or hdr[:6]!=b"\x7fELF\x02\x01" or hdr[16:20]!=b"\x03\0\xb7\0":
                    raise ValueError(f"Expected arm64 driver library: {lib}")
        drivers.append(dict(id=i, name=item["name"], api=meta.get("minApi",0),
                            sha=item["sha256"], library=meta["libraryName"]))
        files[f"assets/drivers/{i}.zip"] = blob
    files["assets/drivers/index.json"] = json.dumps(drivers).encode()
    files["lib/arm64-v8a/libdmhost.so"] = (work / "android/host/libdmhost.so").read_bytes()
    for lib in ("adrenotools","hook_impl","main_hook","file_redirect_hook","gsl_alloc_hook"):
        name = f"lib{lib}.so"
        files["lib/arm64-v8a/" + name] = (work / "android/host" / name).read_bytes()
    at = engine / "third_party/libadrenotools"
    files["assets/licenses/adrenotools.txt"] = (at / "LICENSE").read_bytes()
    files["assets/licenses/liblinkernsbypass.txt"] = (at / "lib/linkernsbypass/LICENSE").read_bytes()
    files["lib/arm64-v8a/libdivashader.so"] = (tmp / "libdivashader.so").read_bytes()
    files["assets/licenses/zstd.txt"] = (zstd / "LICENSE").read_bytes()
    files["assets/licenses/nxnative.txt"] = (engine.parent / "LICENSE").read_bytes()
    files["assets/licenses/sgsr1.txt"] = (engine / "android/shaders/sgsr1.LICENSE").read_bytes()
    files["assets/licenses/MikuMikuSwitchPlugin.txt"] = (src / "licenses/MikuMikuSwitchPlugin.txt").read_bytes()
    files["assets/installer/install.dmp"] = (recipe / "install.dmp").read_bytes()
    for name, expected in support_hashes.items():
        payload = (data / name).read_bytes()
        if hashlib.sha256(payload).hexdigest() != expected:
            raise ValueError(f"Unreviewed installer input: {name}")
        files["assets/installer/" + name] = payload
    for module in ("main","sdk","subsdk0","subsdk1","subsdk2"):
        for kind in ("cuts","fixups","gates","obs","sites"):
            name = f"{module}.{kind}.tsv"
            files["assets/installer/" + name] = (data / "mods" / name).read_bytes()
    files["assets/overlay/layout.tsv"] = (engine / "android/overlay_default.tsv").read_bytes()
    original = src.parent / "tetooo.mp4"
    mobile = tools / "tetooo-mobile.mp4"
    if not mobile.is_file() or mobile.stat().st_mtime < original.stat().st_mtime:
        run("powershell.exe", "-NoProfile", "-File", src / "tools/Prepare-Holiday.ps1")
    files["assets/tetooo.mp4"] = mobile.read_bytes()
    files["assets/switch controller.png"] = (app / "assets/switch controller.png").read_bytes()
    files["assets/mywishforfuture.mp4"] = (src.parent / "mywishforfuture.mp4").read_bytes()
    for name in ui_files:
        files["assets/" + name] = (app / "assets" / name).read_bytes()
    key = json.loads((settings / "signing-key.json").read_text())
    cert = bytes.fromhex(key.pop("cert"))
    entries = [(name, data, 16384 if name.endswith(".so") else 4) for name, data in files.items()]
    parts = build_zip(entries)
    staged = target.with_suffix(".partial.apk")
    try:
        staged.write_bytes(sign_v2(*parts,{k:int(v) for k,v in key.items()},cert))
        run(bt / "apksigner.bat", "verify", staged)
        with zipfile.ZipFile(staged) as apk:
            if any(apk.getinfo("assets/"+video).compress_type != zipfile.ZIP_STORED for video in ("tetooo.mp4","mywishforfuture.mp4")):
                raise ValueError("Video playback needs an uncompressed asset")
            if sorted(apk.namelist()) != sorted(files) or any(apk.read(n) != b for n,b in files.items()):
                raise ValueError("Signed APK failed the installer inventory check")
        print(f"Verified the signed APK and {len(files)} expected entries.")
        staged.replace(target)
    finally:
        staged.unlink(missing_ok=True)
    print(target)

if __name__ == "__main__":
    if "--reuse-host" not in sys.argv:
        build_runtime()
    with tempfile.TemporaryDirectory(prefix="divamix-private-",dir=tools) as directory:
        build(Path(directory))
