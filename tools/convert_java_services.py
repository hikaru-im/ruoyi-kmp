"""Generate Kotlin service contracts and Spring beans from Java service sources."""

from __future__ import annotations

import argparse
from pathlib import Path

import javalang
from javalang.tree import ClassDeclaration, InterfaceDeclaration, MethodDeclaration

from convert_java_controllers import clean_imports, default_body, identifier, render_annotation, render_parameter, render_type


DROP_IMPORT_PARTS = (".dal.mysql.", ".convert.", "cn.hutool.", "lombok.", "org.mapstruct.")


def service_imports(tree, body: str) -> list[str]:
    imports = set()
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
            imports.add(path)
    if "PageResult" in body or "CommonResult" in body:
        imports.add("im.hikaru.ruoyi.framework.common.pojo.*")
    return sorted(imports)


def methods(typ, *, overrides_only: bool = False) -> list[MethodDeclaration]:
    body = typ.body if hasattr(typ, "body") else []
    result = [member for member in body if isinstance(member, MethodDeclaration) and member.name]
    if overrides_only:
        result = [
            member for member in result
            if any(annotation.name.split(".")[-1] == "Override" for annotation in member.annotations)
        ]
    return result


def render_signature(method: MethodDeclaration, *, override: bool = False) -> str:
    return_type = render_type(method.return_type)
    params = ", ".join(render_parameter(parameter) for parameter in method.parameters)
    prefix = "override " if override else ""
    return f"{prefix}fun {identifier(method.name)}({params}): {return_type}"


def convert_interface(source: Path, source_root: Path, target_root: Path) -> None:
    tree = javalang.parse.parse(source.read_text(encoding="utf-8-sig"))
    typ = tree.types[0]
    if not isinstance(typ, InterfaceDeclaration):
        return
    signatures = []
    for method in methods(typ):
        signature = render_signature(method)
        if method.body is not None:
            signature += " " + default_body(render_type(method.return_type))
        signatures.append("    " + signature)
    body = "interface " + typ.name + " {\n" + "\n".join(signatures) + "\n}"
    imports = service_imports(tree, body)
    out = [f"package {tree.package.name}"]
    if imports:
        out.append("\n".join(f"import {item}" for item in imports))
    out.append(body)
    target = target_root / source.relative_to(source_root).with_suffix(".kt")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n\n".join(out) + "\n", encoding="utf-8")


def convert_impl(source: Path, source_root: Path, target_root: Path) -> None:
    tree = javalang.parse.parse(source.read_text(encoding="utf-8-sig"))
    typ = tree.types[0]
    if not isinstance(typ, ClassDeclaration):
        return
    interface_name = next((item.name for item in (typ.implements or []) if getattr(item, "name", "").endswith("Service")), None)
    if interface_name is None:
        interface_name = typ.name.removesuffix("Impl")
    interface_signatures: set[tuple[str, tuple[str, ...]]] = set()
    interface_source = source.with_name(interface_name + ".java")
    if interface_source.exists():
        interface_tree = javalang.parse.parse(interface_source.read_text(encoding="utf-8-sig"))
        for method in methods(interface_tree.types[0]):
            interface_signatures.add(
                (method.name, tuple(render_type(parameter.type) for parameter in method.parameters))
            )
    lines = ["@org.springframework.stereotype.Service", f"class {typ.name} : {interface_name} {{"]
    implementation_methods = [
        method for method in methods(typ)
        if (
            method.name,
            tuple(render_type(parameter.type) for parameter in method.parameters),
        ) in interface_signatures
    ]
    for method in implementation_methods:
        return_type = render_type(method.return_type)
        params = ", ".join(render_parameter(parameter) for parameter in method.parameters)
        body = default_body(return_type)
        if body == "{}":
            lines.append(f"    override fun {identifier(method.name)}({params}): {return_type} {{}}")
        else:
            lines.append(f"    override fun {identifier(method.name)}({params}): {return_type} {body}")
    lines.append("}")
    body = "\n".join(lines)
    imports = service_imports(tree, body)
    # The implemented interface and its parameter/return types are all in the
    # source imports; add a same-package interface import only when needed.
    if interface_name not in body.split("\n", 1)[0]:
        for item in tree.imports:
            if item.path.endswith("." + interface_name):
                imports.append(item.path)
    out = [f"package {tree.package.name}"]
    if imports:
        out.append("\n".join(f"import {item}" for item in sorted(set(imports))))
    out.append(body)
    target = target_root / source.relative_to(source_root).with_suffix(".kt")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n\n".join(out) + "\n", encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("module", choices=["member", "mp", "pay"])
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    source_root = root / "reference" / f"yudao-module-{args.module}" / "src" / "main" / "java"
    target_root = root / "backend" / "features" / args.module / "src"
    interfaces = sorted(source_root.rglob("*Service.java"))
    implementations = sorted(source_root.rglob("*ServiceImpl.java"))
    for source in interfaces:
        convert_interface(source, source_root, target_root)
    for source in implementations:
        convert_impl(source, source_root, target_root)
    print(f"interfaces={len(interfaces)} implementations={len(implementations)} module={args.module}")


if __name__ == "__main__":
    main()
