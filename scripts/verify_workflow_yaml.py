#!/usr/bin/env python3
"""Parse a GitHub Actions workflow while rejecting duplicate YAML mapping keys."""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

try:
    import yaml
    from yaml.constructor import ConstructorError
    from yaml.resolver import BaseResolver
except ImportError as error:  # pragma: no cover - exercised by CI setup
    print(f"ERROR: PyYAML is required to validate workflow YAML: {error}", file=sys.stderr)
    raise SystemExit(2)

class UniqueKeyLoader(yaml.SafeLoader):
    """Safe YAML loader that rejects duplicate keys instead of silently overwriting them."""

def construct_unique_mapping(loader: UniqueKeyLoader, node: yaml.MappingNode, deep: bool = False):
    mapping = {}
    for key_node, value_node in node.value:
        key = loader.construct_object(key_node, deep=deep)
        try:
            duplicate = key in mapping
        except TypeError as error:
            raise ConstructorError("while constructing a mapping", node.start_mark,
                                   "found an unhashable mapping key", key_node.start_mark) from error
        if duplicate:
            raise ConstructorError("while constructing a mapping", node.start_mark,
                                   f"found duplicate key {key!r}", key_node.start_mark)
        mapping[key] = loader.construct_object(value_node, deep=deep)
    return mapping

UniqueKeyLoader.add_constructor(BaseResolver.DEFAULT_MAPPING_TAG, construct_unique_mapping)

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("workflow", type=Path)
    args = parser.parse_args()
    if not args.workflow.is_file():
        print(f"ERROR: workflow file not found: {args.workflow}", file=sys.stderr)
        return 2
    try:
        with args.workflow.open("r", encoding="utf-8") as source:
            document = yaml.load(source, Loader=UniqueKeyLoader)
        if not isinstance(document, dict) or not isinstance(document.get("jobs"), dict):
            raise ValueError("workflow root and jobs must be mappings")
    except (OSError, UnicodeError, yaml.YAMLError, ValueError) as error:
        print(f"ERROR: invalid workflow YAML: {error}", file=sys.stderr)
        return 1
    print(f"Workflow YAML valid (duplicate keys rejected): {args.workflow}")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
