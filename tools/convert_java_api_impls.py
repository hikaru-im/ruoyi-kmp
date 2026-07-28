"""Generate Kotlin internal API implementation beans from Java ApiImpl classes."""

from __future__ import annotations

import argparse
from pathlib import Path

import javalang
from javalang.tree import ClassDeclaration, MethodDeclaration

from convert_java_controllers import default_body, identifier, render_parameter, render_type


DROP_IMPORT_PARTS = (".convert.", ".service.", ".dal.", "cn.hutool.", "lombok.", "org.mapstruct.")


def methods(typ) -> list[MethodDeclaration]:
    return [member for member in typ.body if isinstance(member, MethodDeclaration)]


def imports_for(tree, body: str) -> list[str]:
    result = set()
    for item in tree.imports:
        if item.static:
            continue
        path = item.path + (".*" if item.wildcard else "")
        if any(part in path for part in DROP_IMPORT_PARTS):
            continue
        if path.startswith("java.util."):
            continue
        short = item.path.split(".")[-1]
        if item.wildcard or short in body:
            result.add(path)
    return sorted(result)


def convert(source: Path, source_root: Path, target_root: Path) -> None:
    tree = javalang.parse.parse(source.read_text(encoding="utf-8-sig"))
    typ = tree.types[0]
    if not isinstance(typ, ClassDeclaration):
        return
    api_name = next((item.name for item in (typ.implements or []) if getattr(item, "name", "").endswith("Api")), typ.name.removesuffix("Impl"))
    interface_source = source.with_name(api_name + ".java")
    signatures: set[tuple[str, tuple[str, ...]]] = set()
    if interface_source.exists():
        interface_tree = javalang.parse.parse(interface_source.read_text(encoding="utf-8-sig"))
        for method in methods(interface_tree.types[0]):
            signatures.add((method.name, tuple(render_type(parameter.type) for parameter in method.parameters)))

    lines = ["@org.springframework.stereotype.Service", f"class {typ.name} : {api_name} {{"]
    for method in methods(typ):
        signature = (method.name, tuple(render_type(parameter.type) for parameter in method.parameters))
        if signatures and signature not in signatures:
            continue
        return_type = render_type(method.return_type)
        params = ", ".join(render_parameter(parameter) for parameter in method.parameters)
        body = default_body(return_type)
        lines.append(f"    override fun {identifier(method.name)}({params}): {return_type} {body}")
    lines.append("}")
    body = "\n".join(lines)
    imports = imports_for(tree, body)
    out = [f"package {tree.package.name}"]
    if imports:
        out.append("\n".join(f"import {item}" for item in imports))
    out.append(body)
    target = target_root / source.relative_to(source_root).with_suffix(".kt")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n\n".join(out) + "\n", encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("module", choices=["member", "pay"])
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    source_root = root / "reference" / f"yudao-module-{args.module}" / "src" / "main" / "java"
    target_root = root / "backend" / "features" / args.module / "src"
    files = sorted(source_root.rglob("*ApiImpl.java"))
    for source in files:
        convert(source, source_root, target_root)
    print(f"converted={len(files)} module={args.module}")


if __name__ == "__main__":
    main()
