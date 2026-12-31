import copy
import json
import unittest

from check_mobile_contract import ROOT, SAMPLES, validate, validate_recall


class MobileContractTest(unittest.TestCase):
    def setUp(self):
        self.samples = json.loads(SAMPLES.read_text())
        self.routes = json.loads((ROOT / "api-routes.json").read_text())

    def test_additive_fields_and_query_order(self):
        actual = copy.deepcopy(self.samples)
        search = actual["cases"]["search"]
        search["path"] = "/api/suggestions?day=2024-03-01&q=海边"
        search["response"][0]["future"] = True
        validate(self.samples, actual, self.routes)

    def test_recall(self):
        expected = json.loads((ROOT / "recall-sync.json").read_text())
        actual = copy.deepcopy(expected)
        actual["draft"]["responseFields"]["updatedAt"] = "2026-01-01T00:00:00Z"
        validate_recall(expected, actual, self.routes)
        actual["draft"]["body"]["form"]["rows"][0]["selected"] = 1
        with self.assertRaises(ValueError):
            validate_recall(expected, actual, self.routes)
        with self.assertRaises(ValueError):
            validate_recall(expected, expected, [])

    def test_missing_registered_route(self):
        self.routes.remove("GET /api/home")
        with self.assertRaisesRegex(ValueError, "route inventory"):
            validate(self.samples, self.samples, self.routes)

    def test_drift(self):
        for name, mutate in [
            ("route", lambda c: c["home"].update(path="/api/users")),
            ("unknown request", lambda c: c["highlight"]["body"].update(owner="x")),
            ("bool as version", lambda c: c["highlight"]["body"].update(version=False)),
            ("wrong date", lambda c: c["search"].update(path="/api/suggestions?q=海边")),
            ("missing capacity", lambda c: c["capacity"]["response"].pop("photoBytes")),
            ("wrong type", lambda c: c["capacity"]["response"].update(photoBytes="0")),
            ("card detail leak", lambda c: c["cards"]["response"]["items"][0]["entry"].update(feelings="x")),
            ("missing annual details", lambda c: c["folio"]["response"].pop("details")),
            ("wrong status", lambda c: c["highlight"].update(status=409)),
            ("unknown method", lambda c: c["home"].update(method="POST")),
        ]:
            with self.subTest(name=name):
                actual = copy.deepcopy(self.samples)
                mutate(actual["cases"])
                with self.assertRaises(ValueError):
                    validate(self.samples, actual, self.routes)


if __name__ == "__main__":
    unittest.main()
