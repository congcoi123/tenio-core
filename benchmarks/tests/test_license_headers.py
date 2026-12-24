"""Keep all public first-party Java source headers complete, including tests."""

from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]


def normalized(text):
    return " ".join(re.sub(r"(?m)^\s*\* ?", "", text).split())


def full_header(source, license_text):
    if not source.startswith("/*") or "*/" not in source:
        return False
    return normalized(source[2:source.index("*/")]) == normalized(license_text)


class LicenseHeadersTest(unittest.TestCase):
    def test_public_sources_have_the_full_mit_license(self):
        license_text = (ROOT / "LICENSE").read_text(encoding="utf-8")
        roots = [module / "src" for module in (*ROOT.glob("tenio-*"), *ROOT.glob("tenio-transport/tenio-*"))
                 if (module / "pom.xml").is_file()]
        roots += [ROOT / "benchmarks/src", ROOT / "integrations", ROOT / "docs/examples"]
        java = [p for directory in roots for p in directory.rglob("*.java")
                if "target" not in p.relative_to(ROOT).parts]
        self.assertTrue(java)
        missing = [p.relative_to(ROOT).as_posix() for p in java
                   if not full_header(p.read_text(encoding="utf-8"), license_text)]
        self.assertEqual([], missing, "Incomplete first-party MIT license headers")

    def test_all_jar_modules_include_full_license_resource(self):
        import xml.etree.ElementTree as ET

        ns = {"m": "http://maven.apache.org/POM/4.0.0"}
        pom = ET.parse(ROOT / "pom.xml").getroot()
        modules = [node.text for node in pom.findall("m:modules/m:module", ns)]
        modules.remove("tenio-transport")
        aggregator = ET.parse(ROOT / "tenio-transport/pom.xml").getroot()
        modules += ["tenio-transport/" + node.text
                    for node in aggregator.findall("m:modules/m:module", ns)]
        self.assertTrue(modules)
        license_text = (ROOT / "LICENSE").read_text(encoding="utf-8")
        for module in modules:
            path = ROOT / module / "src/main/resources/META-INF/LICENSE"
            with self.subTest(module=module):
                self.assertTrue(path.is_file(), f"{module} missing MIT resource")
                self.assertEqual(license_text, path.read_text(encoding="utf-8"))

    def test_rejects_truncated_headers_but_allows_comment_decoration(self):
        license_text = (ROOT / "LICENSE").read_text(encoding="utf-8")
        self.assertFalse(full_header("/* The MIT License */\nclass A {}", license_text))
        self.assertFalse(full_header("/*\n" + license_text.split("THE SOFTWARE IS PROVIDED")[0]
                                     + "*/", license_text))
        decorated = "/*\n" + "\n".join(" * " + line for line in license_text.splitlines()) + "\n */"
        self.assertTrue(full_header(decorated, license_text))


if __name__ == "__main__":
    unittest.main()
