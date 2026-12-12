#!/usr/bin/env python3
"""以倉庫鎖定的 MkDocs 1.x 嚴格建置文件。"""
import argparse
from importlib.metadata import version
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]


def build(site_dir):
    installed = version("mkdocs")
    requirements = (ROOT / "requirements-docs.txt").read_text().splitlines()
    if not installed.startswith("1.") or f"mkdocs=={installed}" not in requirements:
        raise SystemExit("MkDocs 版本不符合專案鎖定的 1.x。請核對主題及外掛相容性。")
    # Material 9.7 的跨版本公告與文件診斷分開處理。上方先驗證實際版本。
    env = dict(os.environ, NO_MKDOCS_2_WARNING="1")
    subprocess.run([sys.executable, "-m", "mkdocs", "build", "--strict", "--clean",
                    "--site-dir", site_dir], cwd=ROOT, env=env, check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--site-dir", default="site")
    build(parser.parse_args().site_dir)
