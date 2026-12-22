"""Shrink free-exercise-db's exercise photos into an assets folder for a personal debug build.

The photos are not public domain: the dataset's authors say they were collected from the web and that
they do not own them (docs/DECISIONS.md, D-024). So the output never goes into the repository or a
public build. Point `fitness.gymAssets` in android/local.properties at OUT_DIR, and debug builds pick
the pictures up; release builds never do.

Reads the photos straight from the repository tarball at the same commit as the bundled
exercises.json, without unpacking it, and writes OUT_DIR/exercise-images/<exercise id>/<0|1>.webp:
frame 0 is the start position, frame 1 the end.

Needs Python 3.9+ and Pillow.

    python prepare_exercise_images.py OUT_DIR [--source TARBALL]
"""

import argparse
import io
import json
import re
import sys
import tarfile
import urllib.request
from pathlib import Path

from PIL import Image

# Same snapshot as src/main/assets/free-exercise-db/exercises.json (DATA_SOURCES.md).
COMMIT = "1932bd844ae839ec2d9bcdc95be43f49636ee0d4"
URL = f"https://codeload.github.com/yuhonas/free-exercise-db/tar.gz/{COMMIT}"

BOX = 400  # longest side in px: sharp at half the width of a phone screen
QUALITY = 70  # WebP quality

MEMBER = re.compile(r"^[^/]+/exercises/([^/]+)/([01])\.jpg$")
LIBRARY = Path(__file__).resolve().parent.parent / "src/main/assets/free-exercise-db/exercises.json"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", type=Path, help="assets folder for the build, the value of fitness.gymAssets")
    parser.add_argument("--source", type=Path, help="the repository tarball at COMMIT, instead of downloading it")
    args = parser.parse_args()

    # Only exercises the app knows, so every folder name written below comes from our own data.
    wanted = {e["id"]: len(e["images"]) for e in json.loads(LIBRARY.read_text(encoding="utf-8")) if e.get("images")}
    target = args.out / "exercise-images"

    count, size = 0, 0
    stream = open(args.source, "rb") if args.source else urllib.request.urlopen(URL)
    with stream, tarfile.open(fileobj=stream, mode="r|gz") as tar:
        for member in tar:
            match = MEMBER.match(member.name)
            if not match or not member.isfile() or match.group(1) not in wanted:
                continue
            exercise_id, frame = match.groups()
            data = tar.extractfile(member).read()
            with Image.open(io.BytesIO(data)) as source:
                picture = source.convert("RGB")
            picture.thumbnail((BOX, BOX), Image.LANCZOS)
            dest = target / exercise_id / f"{frame}.webp"
            dest.parent.mkdir(parents=True, exist_ok=True)
            picture.save(dest, "WEBP", quality=QUALITY, method=6)
            count += 1
            size += dest.stat().st_size

    missing = sorted(
        f"{exercise_id}/{frame}"
        for exercise_id, frames in wanted.items()
        for frame in range(frames)
        if not (target / exercise_id / f"{frame}.webp").is_file()
    )
    print(f"{count} pictures, {size / 1e6:.1f} MB, in {target}")
    if missing:
        print(f"{len(missing)} missing, first: {', '.join(missing[:5])}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
