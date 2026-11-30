"""Shared helpers for compat gate unit tests."""
import contextlib
import io
import os
import sys

COMPAT_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if COMPAT_DIR not in sys.path:
    sys.path.insert(0, COMPAT_DIR)


def copybook(*fields):
    """Build fixed-format copybook text: 6-char sequence area + area A/B."""
    return "\n".join("       " + f for f in fields) + "\n"


@contextlib.contextmanager
def captured_stdout():
    buf = io.StringIO()
    old = sys.stdout
    sys.stdout = buf
    try:
        yield buf
    finally:
        sys.stdout = old
