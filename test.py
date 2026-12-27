"""Build and test in one JVM. Pass --renew to accept new snapshots."""
import argparse
import os
from pathlib import Path
import subprocess

from build import ROOT, moblab

parser = argparse.ArgumentParser()
parser.add_argument("--renew", action="store_true")
args = parser.parse_args()
command = moblab.java()
classes = command[-1]
tests = ROOT / "run/moblab/tests"
tests.mkdir(parents=True, exist_ok=True)
subprocess.run([Path(command[0]).with_name("javac"), "-J-Xmx96m", "-encoding", "UTF-8", "-cp", classes,
                "-d", tests, ROOT / "tests/Suite.java"], check=True)
command[-1] = os.pathsep.join(map(str, (classes, tests)))
os.environ.pop("MOBLAB_VANILLA", None)
subprocess.run([*command, "moblab.Suite", *(["--renew"] if args.renew else [])], check=True, cwd=ROOT)
