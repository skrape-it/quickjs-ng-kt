"""Pin worker inputs to the archives produced by this build, before upload."""
from hashlib import sha256
from pathlib import Path

here = Path(__file__).resolve().parent
archives = here.parent / "build" / "distributions"
config = (here.parent / "upstream.properties").read_text()
upstream = next(line.split("=", 1)[1] for line in config.splitlines() if line.startswith("version="))
version = f"{upstream}-1-SNAPSHOT"
patch = (here / "worker.patch").read_text().replace("@version@", version)
for target in ("macosArm64", "linuxArm64", "linuxX64"):
    archive = archives / f"quickjs-ng-kt-{version}-{target}.zip"
    digest = sha256(archive.read_bytes()).hexdigest()
    marker = f"@{target}@"
    if patch.count(marker) != 1:
        raise ValueError(f"Missing SDK pin for {target}")
    patch = patch.replace(marker, digest)
print(patch, end="")
