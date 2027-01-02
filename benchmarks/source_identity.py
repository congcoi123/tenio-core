"""Fingerprint only the public framework/benchmark inputs; no local tooling is required."""
import hashlib
from pathlib import Path


def source_identity(root: Path):
    paths = [root / "pom.xml", root / "configuration.example.xml", root / "checkstyle.xml"]
    for module in sorted((*root.glob("tenio-*"), *root.glob("tenio-transport/tenio-*"))):
        if (module / "pom.xml").is_file():
            paths.append(module / "pom.xml")
            paths.extend(p for p in (module / "src").rglob("*") if p.is_file() and p.name != ".DS_Store")
    for directory in ("src", "tests", "foundation/src"):
        paths.extend(p for p in (root / "benchmarks" / directory).rglob("*")
                     if p.is_file() and "__pycache__" not in p.parts)
    paths.extend(p for p in (root / "benchmarks").glob("*.py") if p.is_file() and p.name != ".DS_Store")
    paths.extend(p for p in (root / "docs/examples").rglob("*.java") if p.is_file() and p.name != ".DS_Store")
    paths.extend(p for p in (root / "benchmarks").glob("*") if p.is_file() and p.suffix in {".cmd", ".sh"})
    digest = hashlib.sha256()
    for path in sorted(set(paths)):
        name = path.relative_to(root).as_posix().encode()
        digest.update(len(name).to_bytes(4, "big"))
        digest.update(name)
        digest.update(hashlib.sha256(path.read_bytes()).digest())
    return {"files": len(set(paths)), "sha256": digest.hexdigest()}
