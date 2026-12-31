"""Check synthetic HTTP exchanges exported by any client. Offline, no credentials."""
import argparse
import json
from pathlib import Path
import re
from urllib.parse import parse_qsl, urlsplit

ROOT = Path(__file__).resolve().parents[1] / "contracts"
SAMPLES = ROOT / "mobile-sync.json"
CASES = {"home", "search", "folio", "capacity", "cards", "highlight"}


def compare(expected, actual, path, additive=False):
    # bool is a subclass of int in Python, but never a valid version in JSON.
    if type(actual) is not type(expected):
        raise ValueError(f"{path} expected {type(expected).__name__}")
    if isinstance(expected, dict):
        if not additive and actual.keys() - expected.keys():
            raise ValueError(f"{path} unexpected field")
        for key, value in expected.items():
            if key not in actual:
                raise ValueError(f"{path}.{key} missing")
            compare(value, actual[key], f"{path}.{key}", additive)
    elif isinstance(expected, list):
        if len(actual) != len(expected):
            raise ValueError(f"{path} wrong number of items")
        for i, value in enumerate(expected):
            compare(value, actual[i], f"{path}[{i}]", additive)
    elif actual != expected:
        # Do not write request or response contents to CI logs.
        raise ValueError(f"{path} differs from fixture")


def target(value):
    url = urlsplit(value)
    if url.scheme or url.netloc or url.fragment or not url.path.startswith("/api/"):
        raise ValueError("Expected a relative API path")
    return url.path, sorted(parse_qsl(url.query, keep_blank_values=True, strict_parsing=True))


def validate(samples, exchanges, routes):
    if set(samples["cases"]) != CASES or set(exchanges["cases"]) != CASES:
        raise ValueError("Expected six named cases")
    compare(samples["serverDay"], exchanges["serverDay"], "serverDay")
    for name, expected in samples["cases"].items():
        actual = exchanges["cases"][name]
        path, query = target(expected["path"])
        route = re.sub(r"/[0-9a-f-]{36}(?=/|$)", "/{id}", path)
        if f"{expected['method']} {route}" not in routes:
            raise ValueError(f"{name} absent from route inventory")
        if target(actual["path"]) != (path, query):
            raise ValueError(f"{name}.path mismatch")
        if actual.keys() != expected.keys():
            raise ValueError(f"{name} missing or unexpected envelope field")
        for field in expected.keys() - {"path"}:
            compare(expected[field], actual[field], f"{name}.{field}", field == "response")


def validate_recall(samples, exchanges, routes):
    # Fixed synthetic UUIDs only. Never print client data on mismatches.
    if not isinstance(exchanges, dict) or set(exchanges) != {"index", "draft"}:
        raise ValueError("Expected index and draft fixtures")
    for name in ("index", "draft"):
        expected, actual = samples[name], exchanges[name]
        if not isinstance(actual, dict) or set(expected) != set(actual):
            raise ValueError(f"{name} invalid envelope")
        method, path = expected["request"].split()
        route = re.sub(r"/[0-9a-f-]{36}$", "/{id}", target(path)[0])
        if f"{method} {route}" not in routes:
            raise ValueError(f"{name} absent from route inventory")
        for field, value in expected.items():
            compare(value, actual[field], f"{name}.{field}", field in ("response", "responseFields"))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", type=Path, help="Synthetic cases in mobile-sync.json format")
    parser.add_argument("--recall", action="store_true", help="Compare recall-sync.json instead")
    args = parser.parse_args()
    try:
        fixture = ROOT / "recall-sync.json" if args.recall else SAMPLES
        check = validate_recall if args.recall else validate
        check(json.loads(fixture.read_text()), json.loads(args.capture.read_text()),
              json.loads((ROOT / "api-routes.json").read_text()))
    except (KeyError, ValueError, AttributeError, TypeError) as exc:
        parser.exit(1, f"Invalid contract capture: {exc}\n")
    print("Recall exchanges match the shared contract." if args.recall else "Six synthetic mobile exchanges match the shared contract.")


if __name__ == "__main__":
    main()
