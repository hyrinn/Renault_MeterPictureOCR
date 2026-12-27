"""Regression test for the actual CSV-to-Excel reporting entry point."""
import csv
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from openpyxl import load_workbook


class DecimalCliTest(unittest.TestCase):
    def test_decimal_scoring_default_and_explicit_opt_out(self):
        script = Path(__file__).resolve().parents[1] / 'meter_ocr_eval.py'
        examples = [
            ('missing.png', '001234.5', '0012345'),
            ('extra.png', '0012345', '001234.5'),
            ('moved.png', '001234.5', '00123.45'),
            ('decimal.png', '001234.5', '001234.5'),
            ('integer.png', '0012345', '0012345'),
            ('comma.png', '001234.5', '001234,5'),
            ('extra_comma.png', '0012345', '001234,5'),
        ]
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            gt, pred = root / 'gt.csv', root / 'pred.csv'
            for file, header, column in [(gt, 'gt', 1), (pred, 'pred', 2)]:
                with file.open('w', newline='', encoding='utf-8') as stream:
                    writer = csv.writer(stream)
                    writer.writerow(['image', header])
                    writer.writerows((item[0], item[column]) for item in examples)

            for flags, expected in [([], [False, False, False, True, True, True, False]),
                                    (['--keep-decimal'], [False, False, False, True, True, True, False]),
                                    (['--ignore-decimal'], [True] * len(examples))]:
                with self.subTest(flags=flags):
                    report = root / 'report.xlsx'
                    result = subprocess.run([sys.executable, str(script), '--gt', str(gt),
                                             '--pred', f'model={pred}', '--out', str(report), *flags],
                                            capture_output=True, text=True)
                    self.assertEqual(result.returncode, 0, result.stderr)
                    book = load_workbook(report, data_only=True)
                    try:
                        rows = list(book['전체_model'].values)
                        columns = rows[0]
                        self.assertEqual([row[columns.index('exact')] for row in rows[1:]], expected)
                        if '--ignore-decimal' not in flags:
                            self.assertEqual(rows[1][columns.index('gt')], '001234.5')
                            self.assertAlmostEqual(rows[1][columns.index('abs_err')], 11110.5)
                    finally:
                        book.close()


if __name__ == '__main__':
    unittest.main()
