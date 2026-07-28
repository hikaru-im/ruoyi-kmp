from pathlib import Path
import sys
import javalang

text = Path(sys.argv[1]).read_text(encoding="utf-8-sig")
tree = javalang.parse.parse(text)
for typ in tree.types:
    print(type(typ).__name__, typ.name, "extends", getattr(typ, "extends", None))
    print("annotations", typ.annotations)
    print("body", typ.body)
    members = typ.body.declarations if hasattr(typ.body, "declarations") else typ.body
    for member in members:
        print(type(member).__name__, getattr(member, "name", None), getattr(member, "type", None), getattr(member, "annotations", None))
        if hasattr(member, "declarators"):
            print("declarators", [(d.name, d.initializer) for d in member.declarators])
