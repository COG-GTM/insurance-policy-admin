"""Shared fixtures for the compat gate unit tests (stdlib only)."""

import contextlib
import io
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

COMPAT_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
for _p in (COMPAT_DIR, os.path.join(COMPAT_DIR, "api")):
    if _p not in sys.path:
        sys.path.insert(0, _p)

import common


def run_quietly(fn, *args):
    """Call fn, capturing stdout. Returns (return value, printed text)."""
    buf = io.StringIO()
    with contextlib.redirect_stdout(buf):
        result = fn(*args)
    return result, buf.getvalue()


class CompatTestCase(unittest.TestCase):
    """Keeps GIT_* overrides, proxies, step summaries, auth headers and the real
    allow-list out of the tests."""

    def setUp(self):
        env = mock.patch.dict(os.environ)
        env.start()
        self.addCleanup(env.stop)
        for key in list(os.environ):
            if (
                key.startswith("GIT_")
                or key.lower().endswith("_proxy")
                or key in ("GITHUB_STEP_SUMMARY", "COMPAT_AUTH_HEADER")
            ):
                del os.environ[key]
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, ignore_errors=True)
        self.patch(
            common, "ALLOWED_FILE", os.path.join(self.tmp, "allowed-changes.json")
        )

    def patch(self, target, name, value):
        p = mock.patch.object(target, name, value)
        p.start()
        self.addCleanup(p.stop)

    def write_file(self, path, text):
        full = os.path.join(self.tmp, path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w") as fh:
            fh.write(text)
        return full


class GitRepoTestCase(CompatTestCase):
    """Runs checks against a throwaway git repo.

    commit_base() commits files on `main` (the base ref) and switches to a
    `feature` branch; edits committed with commit_head() form the PR diff."""

    def setUp(self):
        super().setUp()
        self.root = os.path.join(self.tmp, "repo")
        os.makedirs(self.root)
        self.git("init", "-q", "-b", "main")
        self.patch(common, "ROOT", self.root)
        self.patch(common, "BASE_REF", "main")

    def git(self, *args):
        cmd = [
            "git",
            "-c",
            "core.excludesFile=/dev/null",
            "-c",
            "user.name=compat-test",
            "-c",
            "user.email=compat-test@example.com",
            "-c",
            "commit.gpgsign=false",
            "-c",
            "core.hooksPath=/dev/null",
            *args,
        ]
        return subprocess.run(
            cmd, cwd=self.root, check=True, capture_output=True, text=True
        ).stdout

    def put(self, path, text):
        full = os.path.join(self.root, path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w") as fh:
            fh.write(text)

    def remove(self, path):
        os.remove(os.path.join(self.root, path))

    def commit_base(self, files):
        for path, text in files.items():
            self.put(path, text)
        self.git("add", "-A")
        self.git("commit", "-q", "--allow-empty", "-m", "base")
        self.git("checkout", "-q", "-b", "feature")

    def commit_head(self, files=None, removed=()):
        for path, text in (files or {}).items():
            self.put(path, text)
        for path in removed:
            self.remove(path)
        self.git("add", "-A")
        self.git("commit", "-q", "--allow-empty", "-m", "change")
