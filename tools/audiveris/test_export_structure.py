import json
import tempfile
import unittest
import zipfile
from pathlib import Path
from export_structure import convert


class ExportTests(unittest.TestCase):
    def book(self, folder, sheet):
        path = Path(folder) / "fixture.omr"
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("book.xml", '<book software-version="5.11.0"><sheet number="1"/></book>')
            archive.writestr("sheet#1/sheet#1.xml", sheet)
        return path

    def test_geometry_ignores_slots_duration_and_cautionary(self):
        with tempfile.TemporaryDirectory() as folder:
            omr = self.book(folder, '''<sheet><picture width="1000" height="1400"/><page><system id="1">
            <part><staff><lines><line><point x="100" y="200"/><point x="900" y="400"/></line></lines></staff></part>
            <stack left="100" right="500" expected="3/4" duration="91"><slot time-offset="99"/></stack>
            <stack left="500" right="900" special="CAUTIONARY"/>
            </system></page></sheet>''')
            data = convert(omr)
            self.assertEqual(1, len(data["measures"]))
            self.assertEqual(3, data["measures"][0][6])
            self.assertFalse(data["reviewed"])
            self.assertNotIn("slot", json.dumps(data))

    def test_entities_and_outside_geometry_rejected(self):
        with tempfile.TemporaryDirectory() as folder:
            omr = self.book(folder, '<!DOCTYPE sheet [<!ENTITY x "test">]><sheet/>')
            with self.assertRaises(ValueError):
                convert(omr)


if __name__ == "__main__":
    unittest.main()
