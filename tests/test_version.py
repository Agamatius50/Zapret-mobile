import unittest

from scripts.version import read_version, should_publish


class ReleaseTest(unittest.TestCase):
    def test_initial_and_unchanged(self):
        current = ("0.2.1", 4)
        self.assertTrue(should_publish(current, None))
        self.assertFalse(should_publish(current, current))

    def test_numeric_order(self):
        self.assertTrue(should_publish(("0.10.0", 11), ("0.9.9", 10)))

    def test_cannot_reuse_or_downgrade(self):
        for candidate in [("0.2.2", 4), ("0.2.1", 5), ("0.1.0", 6), ("0.3.0", 1)]:
            with self.subTest(candidate=candidate), self.assertRaises(ValueError):
                should_publish(candidate, ("0.2.1", 4))

    def test_reject_invalid_manifest(self):
        for name, code in [("1.2", 1), ("0.02.1", 4), ("1.0.0", 0), ("1.0.0/beta", 4)]:
            with self.subTest(name=name), self.assertRaises(ValueError):
                read_version(f'<manifest xmlns:a="http://schemas.android.com/apk/res/android" '
                             f'a:versionName="{name}" a:versionCode="{code}"/>')
