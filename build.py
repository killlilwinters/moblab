"""Compile the Java sources locally. No package manager or downloads."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / "tools/moblab"))
import moblab

if __name__ == "__main__":
    moblab.java()
    print("Built Moblab with the local JDK")
