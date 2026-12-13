"""Execute one approved attempt in a process supervised by the private engine."""
from importlib.metadata import version
import os
import json
from pathlib import Path
import sys

from .reproduce_73b import reproduce
from app.execution import boot_id, write_atomic


def main(source, attempt):
    write_atomic(attempt / "worker-identity.json", {"bootId": boot_id(), "processGroup": os.getpgrp()})
    release = json.loads((attempt / "execution.json").read_text())["manifest"]["profile"]
    for name, expected in release["runtime"].items():
        if version(name) != expected:
            raise ValueError(f"Frozen release requires {name}=={expected}")
    result = reproduce(source, attempt / "scientific", False, capture=True)
    return 0 if result["scientificParity"] else 2


if __name__ == "__main__":
    sys.exit(main(Path(sys.argv[1]), Path(sys.argv[2])))
