import gzip
import html
import json
import os
import sys
from pathlib import Path

from google.protobuf import json_format

import index_pb2

ARTIFACTS_DIR = Path(sys.argv[1]).resolve()
SIGNING_KEY = os.environ["SIGNING_KEY_SHA256"]
REPO_DIR = Path.cwd()
APK_DIR = REPO_DIR / "apk"
JAR_DIR = REPO_DIR / "jar"
APK_DIR.mkdir(parents=True, exist_ok=True)
JAR_DIR.mkdir(parents=True, exist_ok=True)

APK_BASE_URL = "https://cdn.jsdelivr.net/gh/rule34kr/komikku-extensions@repo/apk"
JAR_BASE_URL = "https://raw.githubusercontent.com/rule34kr/komikku-extensions/repo/jar"
ICON_BASE_URL = "https://cdn.jsdelivr.net/gh/rule34kr/komikku-extensions@main"
MODULE = "all.teldrive"
ICON_PATH = f"src/all/teldrive/res/mipmap-xhdpi/ic_launcher.png"

index_path = REPO_DIR / "index.json"
if index_path.exists():
    index = json_format.Parse(index_path.read_text(encoding="utf-8"), index_pb2.Index())
else:
    index = index_pb2.Index()

# Replace only this module's previous release; preserve any other catalog entries.
kept = [
    ext for ext in index.extensionList.extensions
    if not ext.packageName.endswith(f".{MODULE}")
]

info_files = list(ARTIFACTS_DIR.glob("**/keiyoushi-source-info.json"))
if len(info_files) != 1:
    raise RuntimeError(f"Expected exactly one source-info file, found {len(info_files)}")

info_file = info_files[0]
info = json.loads(info_file.read_text(encoding="utf-8"))
apk_files = list(ARTIFACTS_DIR.glob("*.apk"))
jar_files = list(ARTIFACTS_DIR.glob("*.jar"))
if len(apk_files) != 1 or len(jar_files) != 1:
    raise RuntimeError(f"Expected one APK and one JAR; found {len(apk_files)} APK(s), {len(jar_files)} JAR(s)")

for old in APK_DIR.glob("tachiyomi-all.teldrive-v*.apk"):
    old.unlink()
for old in JAR_DIR.glob("tachiyomi-all.teldrive-v*.jar"):
    old.unlink()

apk = apk_files[0]
jar = jar_files[0]
(APK_DIR / apk.name).write_bytes(apk.read_bytes())
(JAR_DIR / jar.name).write_bytes(jar.read_bytes())

extension = index_pb2.Extension(
    name=info["name"],
    packageName=info["packageName"],
    resources=index_pb2.Resources(
        apkUrl=f"{APK_BASE_URL}/{apk.name}",
        jarUrl=f"{JAR_BASE_URL}/{jar.name}",
        iconUrl=f"{ICON_BASE_URL}/{ICON_PATH}",
    ),
    extensionLib=info["extensionLib"],
    versionCode=info["versionCode"],
    versionName=info["versionName"],
    contentWarning=info["contentWarning"],
    sources=[
        index_pb2.Source(
            id=int(source["id"]),
            name=source["name"],
            language=source["lang"],
            homeUrl=source["baseUrl"],
            mirrorUrls=source.get("mirrorUrls", []),
        )
        for source in info["sources"]
    ],
)

index.name = "Teldrive"
index.badgeLabel = "TD"
index.signingKey = SIGNING_KEY
index.contact.website = "https://github.com/rule34kr/komikku-extensions"
index.ClearField("extensionListUrl")
index.extensionList.extensions.extend(sorted(
    [*kept, extension],
    key=lambda item: item.packageName,
))

(REPO_DIR / "index.json").write_text(
    json_format.MessageToJson(
        index,
        always_print_fields_with_no_presence=False,
        preserving_proto_field_name=True,
    ),
    encoding="utf-8",
)
(REPO_DIR / "index.pb").write_bytes(
    gzip.compress(index.SerializeToString(deterministic=True))
)

with (REPO_DIR / "index.html").open("w", encoding="utf-8") as output:
    output.write("<!DOCTYPE html>\n<html><head><meta charset=\"UTF-8\"><title>Teldrive extensions</title></head><body><pre>\n")
    for item in index.extensionList.extensions:
        output.write(
            f'<a href="{html.escape(item.resources.apkUrl)}">'
            f'{html.escape(item.name)}</a>\n'
        )
    output.write("</pre></body></html>\n")
