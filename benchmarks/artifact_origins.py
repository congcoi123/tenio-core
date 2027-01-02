"""Check exact reactor class ownership without loading Java classes."""
from pathlib import Path
import re
from zipfile import ZipFile

PREFIXES = ("com/tenio/core/", "com/tenio/common/")
MULTI_RELEASE = re.compile(r"^META-INF/versions/[0-9]+/")
MAX_JAR_ENTRIES = 200_000
MAX_NESTED_JAR_BYTES = 128 * 1024 * 1024


def classes(archive):
    """Normalize multi-release paths; inspect names without inflating class data."""
    names = archive.namelist()
    if len(names) > MAX_JAR_ENTRIES or len(names) != len(set(names)):
        raise ValueError("Too many or duplicate archive entries")
    return {path for name in names
            if (path := MULTI_RELEASE.sub("", name)).startswith(PREFIXES)
            and path.endswith(".class")}


def jar_classes(path):
    with ZipFile(path) as archive:
        return classes(archive)


def reserved_classes(reactor):
    """Inventory the exact candidate classes and reject overlapping module owners."""
    owned = set()
    for path in reactor:
        found = jar_classes(path)
        if not found or found & owned:
            raise ValueError(f"Empty or overlapping reactor class ownership: {path}")
        owned.update(found)
    return owned


def verify_classpath(reactor, external):
    """Reject duplicate providers of candidate classes, independent of file names."""
    owned = reserved_classes(reactor)
    for path in external:
        if overlap := owned & jar_classes(path):
            raise ValueError(f"Duplicate reactor class origin in {Path(path).name}: {min(overlap)}")
