"""Prepare ARM64 native libraries and snapshot metadata for the local dual-backend build."""
import hashlib
import sys
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
artifact = Path(sys.argv[1])
expected = "3fd0547c2b2cf6f59419c121a8e0a327cb54b3c22a761f1c3fe9ac8b49dcd3e2"
with artifact.open("rb") as stream:
    checksum = hashlib.sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        checksum.update(chunk)
    digest = checksum.hexdigest()
if digest != expected:
    sys.exit("Expected the official v0.15.0-preview ARM64 APK")
target = root / "artifacts/deck-inputs"
with zipfile.ZipFile(artifact) as apk:
    for name in apk.namelist():
        if name.endswith("/libdsh_phone_control_core.so"):
            old = target / "jniLibs/arm64-v8a/libdsh_phone_control_core.so"
            if old.exists() and old.read_bytes() == apk.read(name):
                old.unlink()  # Remove only our previously extracted upstream copy.
            continue
        if name.startswith("lib/arm64-v8a/") and name.endswith(".so"):
            dest = target / "jniLibs/arm64-v8a" / Path(name).name
        elif name in {"assets/snapshot.sha256", "assets/plugin-hard-manifest.json"}:
            dest = target / name
        else:
            continue
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_bytes(apk.read(name))

# The guest loads the exact tool definitions shipped in the verified upstream APK.
import json
import gzip
import base64
import tarfile
prefix = "home/.dsh/profiles/web/node_modules/@dsh-android/dsh-android-phone-control/"
files = {f"lib/{name}.js" for name in ("index","native-bridge","native-client","native-image-delivery")}
report_prefix = prefix.replace("dsh-android-phone-control/", "dsh-android-bridge/")
report_files = {f"lib/{name}.js" for name in ("shared-notifications", "notify-projection", "route-auth")}
reports = {}
phone_tools = {}
with zipfile.ZipFile(artifact) as apk, apk.open("assets/snapshot.tar.xz") as snapshot:
    with tarfile.open(fileobj=snapshot, mode="r|xz") as archive:
        for member in archive:
            if member.name.startswith(prefix) and member.name[len(prefix):] in files:
                phone_tools[member.name[len(prefix):]] = archive.extractfile(member).read().decode()
            if member.name.startswith(report_prefix) and member.name[len(report_prefix):] in report_files:
                reports[member.name[len(report_prefix):]] = archive.extractfile(member).read().decode()
            if phone_tools.keys() == files and reports.keys() == report_files:
                break
if reports.keys() != report_files:
    sys.exit("Missing upstream notification modules")
# Keep the upstream event projection. Replace its three built-in file destinations
# with the guest-to-Android report sink and omit unrelated live/legacy transcripts.
module = "lib/shared-notifications.js"
for before, after in [
    ("const appendNotify = (entry) => {", "const appendNotify = (entry) => { if (options.onReport) { if (entry.kind === 'report') options.onReport({ts:new Date().toISOString(), ...entry}); return; }"),
    ("if (shouldPopupReport(report.outcome))", "if (!options.onReport && shouldPopupReport(report.outcome))"),
    ("live(session, ev);", "if (!options.onReport) live(session, ev);"),
]:
    if reports[module].count(before) != 1:
        sys.exit("Unexpected upstream notification projection")
    reports[module] = reports[module].replace(before, after)
encoded = gzip.compress(json.dumps(reports, ensure_ascii=False).encode(), mtime=0)
(target / "assets/deck-report-modules.gz.b64").write_bytes(base64.b64encode(encoded))
if phone_tools.keys() != files:
    sys.exit("Missing upstream phone tool modules")
def replace_once(file, before, after):
    if phone_tools[file].count(before) != 1:
        sys.exit("Unexpected upstream tool definition: " + file)
    phone_tools[file] = phone_tools[file].replace(before, after)

bridge = "lib/native-bridge.js"
replace_once(bridge, "import { assertNativeEndpoint,", "import { connectDisplayTools } from './display-connector.js';\nimport { assertNativeEndpoint,")
replace_once(bridge, "nativeControlEndpoint(options.filesDir ?? process.env.DSH_FILES_DIR)", "'/deck-display-tools'")
replace_once(bridge, "createNativeClient({ endpoint: resolved })", "createNativeClient({ endpoint: resolved, connector: connectDisplayTools })")
# Keep the original definitions and admission checks; register only the implemented host calls.
index = "lib/index.js"
phone_tools[index] = phone_tools[index].replace("ctx.tools.register(", "register(")
replace_once(index, "function registerPhoneControlTools(ctx, bridge) {", """function registerPhoneControlTools(ctx, bridge) {
    const names = new Set(['android_device_info', 'android_privilege_status', 'android_screen_list',
        'android_vdisplay_create', 'android_vdisplay_status', 'android_vdisplay_destroy', 'android_app_launch',
        'android_ui_dump', 'android_ui_detail', 'android_screenshot', 'android_read_region',
        'android_ui_global', 'android_ui_click', 'android_ui_input', 'android_ui_scroll', 'android_ui_swipe', 'android_shell_exec', 'android_env_prepare']);
    const register = (tool, ...options) => { if (names.has(tool.name)) ctx.tools.register(tool, ...options); };
""")
replace_once(index, "执行返回、回主屏幕等系统动作。", "在 DD 虚拟屏返回上一页。action 填 back。")
replace_once(index, "使用已授权的 Shizuku 执行只读系统查询。屏幕动作使用统一屏幕工具。",
    "查询 Android 宿主。可用命令：id、whoami、uptime、uname -m、wm size、wm density，以及 getprop ro.product.model、ro.build.version.sdk 或 ro.build.version.release。")
replace_once(index, "registerPhoneControlTools(ctx, createPhoneControlBridge(ctx));",
    "registerPhoneControlTools(ctx, createPhoneControlBridge(ctx));\n    console.info('[deck-display-tools] registered pid=' + process.pid);")
(target / "assets/deck-phone-tools.json").write_text(json.dumps(phone_tools, ensure_ascii=False))
