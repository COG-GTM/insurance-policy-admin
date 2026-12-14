"""Shared fixtures for the compat gate unit tests."""
import contextlib
import io
import os
import sys
from unittest import mock

COMPAT_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
for p in (COMPAT_DIR, os.path.join(COMPAT_DIR, "api")):
    if p not in sys.path:
        sys.path.insert(0, p)


def run_quiet(fn, *args, **kwargs):
    """Call fn with stdout captured and no GitHub step summary; return (result, stdout)."""
    buf = io.StringIO()
    env = {k: v for k, v in os.environ.items() if k != "GITHUB_STEP_SUMMARY"}
    with mock.patch.dict(os.environ, env, clear=True), contextlib.redirect_stdout(buf):
        result = fn(*args, **kwargs)
    return result, buf.getvalue()
