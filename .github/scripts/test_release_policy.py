import unittest

from release_policy import changed_release_identity


class ReleasePolicyTest(unittest.TestCase):
    def setUp(self):
        self.release = {
            "versionCode": 123,
            "versionName": "1.0.115",
            "releaseTag": "nchat-v1.0.115",
            "releaseNotes": "Current release notes",
        }

    def test_same_release_identity_is_not_a_new_release(self):
        self.assertEqual([], changed_release_identity(self.release, dict(self.release)))

    def test_release_notes_only_change_does_not_publish_same_version(self):
        edited_notes = {**self.release, "releaseNotes": "Phone-test notes"}
        self.assertEqual([], changed_release_identity(self.release, edited_notes))

    def test_version_code_change_enables_release(self):
        next_version = {**self.release, "versionCode": 124}
        self.assertEqual(["versionCode"], changed_release_identity(self.release, next_version))

    def test_version_name_and_tag_changes_are_detected(self):
        next_version = {
            **self.release,
            "versionName": "1.0.116",
            "releaseTag": "nchat-v1.0.116",
        }
        self.assertEqual(
            ["versionName", "releaseTag"],
            changed_release_identity(self.release, next_version),
        )


if __name__ == "__main__":
    unittest.main()
