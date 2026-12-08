"""Run the published MMD client headlessly, with a seeded Python RNG.

Only the optional explanation GUI import is stubbed. Strategy and protocol code
come from the unmodified checkout supplied as the first argument.
"""
import random
import runpy
import sys
import types
from pathlib import Path

source = Path(sys.argv[1]).resolve() / "src"
seed = int(sys.argv[2])
arguments = sys.argv[3:]
random.seed(seed)
sys.modules["PySimpleGUI"] = types.ModuleType("PySimpleGUI")
sys.path.insert(0, str(source))
sys.argv = [str(source / "main.py"), *arguments]
runpy.run_path(str(source / "main.py"), run_name="__main__")
