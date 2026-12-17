"""Validate TermKite's resource keys and positional format arguments across locales."""

from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET


RES = Path(__file__).resolve().parents[2] / "main" / "res"
FORMAT_ARG = re.compile(r"%(?:%|n|([1-9]\d*)\$([-#+ 0,(<]*\d*(?:\.\d+)?[a-zA-Z]))")


def read_catalog(folder: str) -> dict:
    catalog = {}
    for path in sorted((RES / folder).glob("*.xml")):
        for entry in ET.parse(path).getroot():
            if entry.tag not in ("string", "plurals"):
                continue
            name = entry.attrib["name"]
            if name in catalog:
                raise AssertionError(f"Duplicate resource {folder}:{name}")
            catalog[name] = entry
    return catalog


def signatures(entry: ET.Element) -> set:
    variants = entry if entry.tag == "plurals" else [entry]
    return {
        frozenset((index, spec[-1]) for index, spec in FORMAT_ARG.findall("".join(item.itertext())) if index)
        for item in variants
    }


class AndroidStringsTest(unittest.TestCase):
    def test_chinese_has_all_translatable_english_keys(self):
        english = read_catalog("values")
        chinese = read_catalog("values-zh")
        translatable = {
            name for name, entry in english.items() if entry.get("translatable", "true") != "false"
        }
        self.assertEqual(translatable, chinese.keys())

    def test_locales_keep_format_argument_indices_and_types(self):
        english = read_catalog("values")
        chinese = read_catalog("values-zh")
        for name, translation in chinese.items():
            with self.subTest(resource=name):
                self.assertEqual(english[name].tag, translation.tag)
                self.assertEqual(signatures(english[name]), signatures(translation))
                if translation.tag == "plurals":
                    self.assertIn("other", {item.attrib["quantity"] for item in translation})


if __name__ == "__main__":
    unittest.main()
