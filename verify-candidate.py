"""Report the exact local publication size. Freeze the reviewed SDK bytes per candidate."""
import hashlib
from pathlib import Path
import sys


def audit(repository: Path, version: str) -> None:
    root = repository / "it/skrape"
    modules = [p for p in root.glob("quickjs-ng-kt*") if (p / version).is_dir()]
    if len(modules) != 15:
        raise ValueError(f"Expected 15 publications, found {len(modules)}")
    files = sorted(path for module in modules for path in (module / version).iterdir())
    artifacts = [file for file in files if file.suffix not in {".md5", ".sha1", ".sha256", ".sha512"}]
    pins = []
    for path in artifacts:
        checksum = hashlib.sha256(path.read_bytes()).hexdigest()
        if path.with_name(path.name + ".sha256").read_text().strip() != checksum:
            raise ValueError(f"Bad checksum for {path.name}")
        if path.suffix == ".zip":
            pins.append(f"{checksum}  {path.relative_to(repository)}\n")
    if len(pins) != 3:
        raise ValueError("Expected three browser SDKs")
    lock = repository / f"{version}.sha256"
    try:
        with lock.open("x") as stream:
            stream.writelines(pins)
    except FileExistsError:
        if lock.read_text() != "".join(pins):
            raise ValueError("SDK bytes changed for the same candidate version") from None
    for group in (artifacts, files):
        print(len(group), "files,", sum(p.stat().st_size for p in group), "bytes")
    print("Verified local SDK manifest", lock)


if __name__ == "__main__":
    audit(Path(sys.argv[1]), sys.argv[2])
