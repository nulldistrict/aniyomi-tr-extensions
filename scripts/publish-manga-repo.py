"""Regenerates the manga extension repo (run inside the checked-out `repo-manga` branch).

Writes index.pb / index.json (Mihon 0.17+), index.min.json + repo.json (older forks),
apk/ and icon/ from the build output in $ARTIFACTS_DIR.
"""

import gzip
import json
import os
import re
import subprocess
from pathlib import Path
from zipfile import ZipFile

from google.protobuf import json_format

import manga_index_pb2 as pb

REPO = "nulldistrict/aniyomi-tr-extensions"
BRANCH = "repo-manga"
RAW_BASE = f"https://raw.githubusercontent.com/{REPO}/{BRANCH}"
SIGNING_KEY = "949366495bce234f1f44ad436360b388fff642426b781c681ccc7fe9dcc07a5b"
WEBSITE = f"https://github.com/{REPO}"

APPLICATION_ICON_320_REGEX = re.compile(r"^application-icon-320:'([^']+)'", re.MULTILINE)

ARTIFACTS_DIR = Path(os.environ["ARTIFACTS_DIR"])
REPO_DIR = Path.cwd()
APK_DIR = REPO_DIR / "apk"
ICON_DIR = REPO_DIR / "icon"


def aapt() -> Path:
    *_, build_tools = sorted((Path(os.environ["ANDROID_HOME"]) / "build-tools").iterdir())
    return build_tools / "aapt"


for d in (APK_DIR, ICON_DIR):
    d.mkdir(exist_ok=True)
    for f in d.iterdir():
        f.unlink()

extensions: list[pb.Extension] = []
for info_file in sorted(ARTIFACTS_DIR.glob("**/keiyoushi-source-info.json")):
    info = json.loads(info_file.read_text(encoding="utf-8"))
    package = info["packageName"]
    apk = next((info_file.parent / "outputs/apk").glob("*/*.apk"))
    apk_name = apk.name.replace("-release.apk", ".apk")
    (APK_DIR / apk_name).write_bytes(apk.read_bytes())

    badging = subprocess.check_output([aapt(), "dump", "--include-meta-data", "badging", apk]).decode()
    icon = APPLICATION_ICON_320_REGEX.search(badging).group(1)
    with ZipFile(apk) as z:
        (ICON_DIR / f"{package}.png").write_bytes(z.read(icon))

    extensions.append(
        pb.Extension(
            name=info["name"],
            packageName=package,
            resources=pb.Resources(
                apkUrl=f"{RAW_BASE}/apk/{apk_name}",
                iconUrl=f"{RAW_BASE}/icon/{package}.png",
            ),
            extensionLib=info["extensionLib"],
            versionCode=info["versionCode"],
            versionName=info["versionName"],
            contentWarning=info["contentWarning"],
            sources=[
                pb.Source(
                    id=int(s["id"]),
                    name=s["name"],
                    language=s["lang"],
                    homeUrl=s["baseUrl"],
                    mirrorUrls=s.get("mirrorUrls", []),
                )
                for s in info["sources"]
            ],
        )
    )

extensions.sort(key=lambda e: e.packageName)

index = pb.Index(
    name="Manga TR",
    badgeLabel="TR",
    signingKey=SIGNING_KEY,
    contact=pb.Contact(website=WEBSITE),
    extensionList=pb.ExtensionList(extensions=extensions),
)

(REPO_DIR / "index.json").write_text(
    json_format.MessageToJson(index, preserving_proto_field_name=True), encoding="utf-8"
)
(REPO_DIR / "index.pb").write_bytes(gzip.compress(index.SerializeToString(deterministic=True), mtime=0))

legacy = [
    {
        "name": f"Tachiyomi: {e.name}",
        "pkg": e.packageName,
        "apk": e.resources.apkUrl.rsplit("/", 1)[-1],
        "lang": e.sources[0].language if len(e.sources) == 1 else "all",
        "code": e.versionCode,
        "version": e.versionName,
        "nsfw": 1 if e.contentWarning > 1 else 0,
        "sources": [
            {"name": s.name, "lang": s.language, "id": str(s.id), "baseUrl": s.homeUrl}
            for s in e.sources
        ],
    }
    for e in extensions
]
(REPO_DIR / "index.min.json").write_text(
    json.dumps(legacy, ensure_ascii=False, separators=(",", ":")), encoding="utf-8"
)
(REPO_DIR / "repo.json").write_text(
    json.dumps(
        {
            "index_v2": f"{RAW_BASE}/index.pb",
            "meta": {
                "name": index.name,
                "shortName": index.badgeLabel,
                "website": WEBSITE,
                "signingKeyFingerprint": SIGNING_KEY,
            },
        },
        ensure_ascii=False,
        indent=2,
    ),
    encoding="utf-8",
)
