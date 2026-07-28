from pathlib import Path
import sys
import javalang

root = Path(sys.argv[1])
files = sorted(root.rglob("*.java"))
ok = bad = 0
for file in files:
    try:
        javalang.parse.parse(file.read_text(encoding="utf-8-sig"))
        ok += 1
    except Exception as exc:
        bad += 1
        print(file, type(exc).__name__, exc)
print(f"ok={ok} bad={bad}")
