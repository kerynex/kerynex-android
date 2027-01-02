"""Guard Kotlin page naming and explicit ownership of nested classes."""
import re
from pathlib import Path

root = Path(__file__).resolve().parents[1]
forbidden = re.compile(r"\binner\s+(?:(?:open|abstract|private|internal|protected|public)\s+)*class\b|\b(?:class|interface|object|typealias)\s+\w+Page\b")
errors = []
for module in ("app", "lib_core", "lib_ktv"):
    for path in (root / module / "src").rglob("*.kt"):
        source = path.read_text(encoding="utf-8")
        for match in forbidden.finditer(source):
            line = source.count("\n", 0, match.start()) + 1
            errors.append(f"{path.relative_to(root)}:{line} remove {match.group()}")
if errors:
    raise SystemExit("\n".join(errors))
