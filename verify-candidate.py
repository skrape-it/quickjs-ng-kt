"""Audit one local candidate before compiling or executing any of its SDKs."""
import hashlib
import json
from pathlib import Path
import sys

MODULE = "quickjs-ng-kt"
SIDECARS = {".md5", ".sha1", ".sha256", ".sha512"}


def audit(repository: Path, version: str) -> None:
    root = repository / "it/skrape"
    if not version or version in {".", ".."} or Path(version).name != version or version.endswith("-SNAPSHOT"):
        raise ValueError("Expected a candidate version")
    modules = {m.name for m in root.glob(MODULE + "*") if (m / version).is_dir()}
    web = {f"{MODULE}-js", f"{MODULE}-wasm-js"}
    if len(modules) != 17 or not modules.issuperset(web | {MODULE}):
        raise ValueError(f"Expected 17 publications including both web modules, found {sorted(modules)}")

    expected = set()
    for module in modules:
        base = root / module / version
        prefix = f"{module}-{version}"
        expected.update(base / (prefix + suffix) for suffix in (".pom", ".module", "-notices.txt", "-sources.jar"))
        if not version.endswith("-rc.1"):
            expected.add(base / (prefix + "-javadoc.jar"))
        if module in web:
            bundled = (base / f"{prefix}-notices.txt").read_bytes()
            if not bundled.endswith(Path(__file__).with_name("native").joinpath("web-NOTICES.txt").read_bytes()):
                raise ValueError(f"Missing WebAssembly notices for {module}")
        metadata = json.loads((base / f"{prefix}.module").read_text())
        component = metadata["component"]
        if (component["group"], component["module"], component["version"]) != ("it.skrape", MODULE, version):
            raise ValueError(f"Unexpected component for {module}")
        if module == MODULE:
            targets = [v["available-at"] for v in metadata["variants"] if "available-at" in v]
            if {t["module"] for t in targets} != modules - {MODULE} or any(
                (t["group"], t["version"]) != ("it.skrape", version) for t in targets
            ):
                raise ValueError("Incomplete or inconsistent multiplatform metadata")
            expected.add(base / (prefix + "-kotlin-tooling-metadata.json"))
        for variant in metadata["variants"]:
            for item in variant.get("files", []):
                name = item["url"]
                if Path(name).name != name or not name.startswith(prefix):
                    raise ValueError("Unexpected artifact URL")
                path = base / name
                if hashlib.sha256(path.read_bytes()).hexdigest() != item["sha256"]:
                    raise ValueError(f"Metadata does not match {name}")
                expected.add(path)

    pins = Path(__file__).with_name("sdk.sha256").read_text()
    if len(pins.splitlines()) != 3:
        raise ValueError("Expected three reviewed SDKs")
    for line in pins.splitlines():
        checksum, relative = line.split()
        pinned = Path(relative).parent.name
        if version == pinned.removesuffix("-rc.1"):
            relative = relative.replace(pinned, version)
        artifact = repository / relative
        if artifact.parent != root / MODULE / version or hashlib.sha256(artifact.read_bytes()).hexdigest() != checksum:
            raise ValueError(f"Unreviewed browser SDK {relative}")
        expected.add(artifact)
    files = {path for module in modules for path in (root / module / version).iterdir()}
    artifacts = {file for file in files if file.suffix not in SIDECARS}
    if artifacts != expected:
        raise ValueError(f"Missing or unexpected artifacts: {sorted(p.name for p in artifacts ^ expected)}")
    if files != artifacts | {Path(str(p) + s) for p in artifacts for s in SIDECARS}:
        raise ValueError("Incomplete checksum set")
    for path in artifacts:
        payload = path.read_bytes()
        for suffix in SIDECARS:
            checksum = hashlib.new(suffix[1:], payload).hexdigest()
            if path.with_name(path.name + suffix).read_text().strip() != checksum:
                raise ValueError(f"Bad {suffix} checksum for {path.name}")
    for group in (artifacts, files):
        print(len(group), "files,", sum(p.stat().st_size for p in group), "bytes")


if __name__ == "__main__":
    audit(Path(sys.argv[1]), sys.argv[2])
