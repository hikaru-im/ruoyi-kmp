"""Generate Kotlin controller route skeletons from the reference Java modules.

The generated classes intentionally preserve the HTTP, security, tenant and
request-parameter contracts first. Service wiring and business bodies are
ported separately once the route surface compiles.
"""

from __future__ import annotations

import argparse
import keyword
import re
from pathlib import Path

import javalang
from javalang.tree import (
    Annotation,
    BasicType,
    ClassReference,
    ElementArrayValue,
    ElementValuePair,
    Literal,
    MemberReference,
    MethodDeclaration,
    ReferenceType,
)


TYPE_MAP = {
    "Integer": "Int",
    "Long": "Long",
    "Short": "Short",
    "Byte": "Byte",
    "Float": "Float",
    "Double": "Double",
    "Boolean": "Boolean",
    "Character": "Char",
    "String": "String",
    "Object": "Any",
    "Void": "Unit",
}

KOTLIN_KEYWORDS = {
    "as", "break", "class", "continue", "do", "else", "false", "for", "fun",
    "if", "in", "interface", "is", "null", "object", "package", "return", "super",
    "this", "throw", "true", "try", "typealias", "typeof", "val", "var", "when", "while",
}

MAPPING_ANNOTATIONS = {
    "RequestMapping", "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping",
}

DROP_ANNOTATIONS = {"Slf4j", "SneakyThrows"}

DROP_IMPORT_PARTS = (
    ".convert.",
    ".service.",
    ".dal.",
    "cn.hutool.",
    "lombok.",
    "org.mapstruct.",
)


def identifier(name: str) -> str:
    return f"`{name}`" if name in KOTLIN_KEYWORDS or keyword.iskeyword(name) else name


def render_type(node) -> str:
    if node is None:
        return "Unit"
    if isinstance(node, BasicType):
        base = {
            "void": "Unit", "int": "Int", "long": "Long", "boolean": "Boolean",
            "double": "Double", "float": "Float", "short": "Short", "byte": "Byte", "char": "Char",
        }.get(node.name, node.name)
    elif isinstance(node, ReferenceType):
        base = TYPE_MAP.get(node.name, node.name)
        if node.arguments:
            args = []
            for arg in node.arguments:
                arg_type = getattr(arg, "type", None)
                args.append(render_type(arg_type) if arg_type is not None else "*")
            base += "<" + ", ".join(args) + ">"
        elif base in {"PayClient"}:
            base += "<*>"
        if node.sub_type:
            base += "." + render_type(node.sub_type)
    else:
        base = str(node)

    dimensions = getattr(node, "dimensions", None) or []
    for _ in dimensions:
        if base == "Byte":
            base = "ByteArray"
        elif base == "Int":
            base = "IntArray"
        elif base == "Long":
            base = "LongArray"
        else:
            base = f"Array<{base}>"
    return base


def render_value(value) -> str:
    if isinstance(value, Literal):
        return value.value
    if isinstance(value, MemberReference):
        return f"{value.qualifier}.{value.member}" if value.qualifier else value.member
    if isinstance(value, ClassReference):
        return f"{render_type(value.type)}::class"
    if isinstance(value, ElementArrayValue):
        return "[" + ", ".join(render_value(item) for item in value.values) + "]"
    if isinstance(value, Annotation):
        return render_annotation(value).removeprefix("@")
    return str(value)


def annotation_pairs(annotation: Annotation) -> list[ElementValuePair]:
    if isinstance(annotation.element, list):
        return [item for item in annotation.element if isinstance(item, ElementValuePair)]
    if isinstance(annotation.element, ElementValuePair):
        return [annotation.element]
    return []


def render_mapping(annotation: Annotation) -> str:
    name = annotation.name.split(".")[-1]
    if annotation.element is None:
        return f"@{name}"
    if isinstance(annotation.element, Literal):
        return f"@{name}({render_value(annotation.element)})"

    pairs = annotation_pairs(annotation)
    path_pair = next((pair for pair in pairs if pair.name in {"value", "path"}), None)
    other_pairs = [pair for pair in pairs if pair is not path_pair]
    arguments: list[str] = []
    if path_pair is not None:
        value = path_pair.value
        if isinstance(value, ElementArrayValue):
            arguments.extend(render_value(item) for item in value.values)
        else:
            arguments.append(render_value(value))
    for pair in other_pairs:
        rendered = render_value(pair.value)
        if pair.name in {"consumes", "produces"} and not isinstance(pair.value, ElementArrayValue):
            rendered = f"[{rendered}]"
        arguments.append(f"{pair.name} = {rendered}")
    return f"@{name}(" + ", ".join(arguments) + ")"


def render_annotation(annotation: Annotation) -> str:
    name = annotation.name.split(".")[-1]
    if name in DROP_ANNOTATIONS:
        return ""
    if name in MAPPING_ANNOTATIONS:
        return render_mapping(annotation)
    if annotation.element is None:
        return f"@{name}"
    if name == "Parameters" and isinstance(annotation.element, ElementArrayValue):
        values = ", ".join(render_value(value) for value in annotation.element.values)
        return f"@Parameters({values})"
    if isinstance(annotation.element, Literal):
        return f"@{name}({render_value(annotation.element)})"
    pairs = annotation_pairs(annotation)
    if pairs:
        rendered_pairs = []
        for pair in pairs:
            value = render_value(pair.value)
            if pair.name == "operateType" and not isinstance(pair.value, ElementArrayValue):
                value = f"[{value}]"
            rendered_pairs.append(f"{pair.name} = {value}")
        args = ", ".join(rendered_pairs)
        return f"@{name}({args})"
    return f"@{name}({render_value(annotation.element)})"


def is_optional(parameter) -> bool:
    for annotation in parameter.annotations:
        name = annotation.name.split(".")[-1]
        if name not in {"RequestParam", "RequestBody", "PathVariable"}:
            continue
        for pair in annotation_pairs(annotation):
            if pair.name == "required" and isinstance(pair.value, Literal) and pair.value.value == "false":
                return True
    return False


def render_parameter(parameter) -> str:
    annotations = [render_annotation(annotation) for annotation in parameter.annotations]
    annotations = [annotation for annotation in annotations if annotation]
    ptype = render_type(parameter.type)
    if parameter.varargs:
        ptype = "vararg " + ptype
    elif is_optional(parameter) and not ptype.endswith("?"):
        ptype += "?"
    prefix = " ".join(annotations)
    if prefix:
        prefix += " "
    return f"{prefix}{identifier(parameter.name)}: {ptype}"


def default_body(return_type: str) -> str:
    if return_type == "Unit":
        return "{}"
    if return_type.startswith("CommonResult"):
        return "= CommonResult()"
    if return_type.startswith("PageResult"):
        return "= PageResult.empty()"
    if return_type in {"Boolean", "boolean"}:
        return "= false"
    if return_type == "String":
        return '= ""'
    if return_type == "ByteArray":
        return "= byteArrayOf()"
    if return_type.startswith("List<"):
        return "= emptyList()"
    if return_type.startswith("Set<"):
        return "= emptySet()"
    if return_type.startswith("Map<"):
        return "= emptyMap()"
    return '= TODO("Route body is migrated with its service")'


def clean_imports(tree, output_text: str, extra_imports: set[str]) -> list[str]:
    imports = set(extra_imports)
    for source_import in tree.imports:
        if source_import.static:
            continue
        path = source_import.path + (".*" if source_import.wildcard else "")
        if any(part in path for part in DROP_IMPORT_PARTS):
            continue
        if path.startswith("java.util."):
            continue
        short = source_import.path.split(".")[-1]
        if source_import.wildcard or short in output_text:
            imports.add(path)
    if "CommonResult" in output_text or "PageResult" in output_text:
        imports.add("im.hikaru.ruoyi.framework.common.pojo.*")
    return sorted(imports)


def resolve_static_imports(tree, output_text: str) -> tuple[str, set[str]]:
    imports: set[str] = set()
    for source_import in tree.imports:
        if not source_import.static or source_import.wildcard:
            continue
        owner, member = source_import.path.rsplit(".", 1)
        if not re.search(rf"\b{re.escape(member)}\b", output_text):
            continue
        owner_name = owner.rsplit(".", 1)[-1]
        output_text = re.sub(rf"\b{re.escape(member)}\b", f"{owner_name}.{member}", output_text)
        imports.add(owner)
    return output_text, imports


def convert_file(source: Path, source_root: Path, target_root: Path) -> None:
    tree = javalang.parse.parse(source.read_text(encoding="utf-8-sig"))
    if not tree.types:
        return
    controller = tree.types[0]

    class_annotations = [render_annotation(annotation) for annotation in controller.annotations]
    class_annotations = [annotation for annotation in class_annotations if annotation]
    body_lines: list[str] = []
    for member in controller.body:
        if not isinstance(member, MethodDeclaration) or "public" not in (member.modifiers or set()):
            continue
        annotations = [render_annotation(annotation) for annotation in member.annotations]
        annotations = [annotation for annotation in annotations if annotation]
        body_lines.extend("    " + annotation for annotation in annotations)
        return_type = render_type(member.return_type)
        params = ", ".join(render_parameter(parameter) for parameter in member.parameters)
        body_lines.append(
            f"    fun {identifier(member.name)}({params}): {return_type} {default_body(return_type)}"
        )
        body_lines.append("")
    if body_lines and body_lines[-1] == "":
        body_lines.pop()

    pre_import_body = "\n".join(class_annotations + [f"class {controller.name} {{"] + body_lines + ["}"])
    pre_import_body, static_imports = resolve_static_imports(tree, pre_import_body)
    imports = clean_imports(tree, pre_import_body, static_imports)
    parts = [f"package {tree.package.name}"]
    if imports:
        parts.append("\n".join(f"import {item}" for item in imports))
    parts.append(pre_import_body)
    target = target_root / source.relative_to(source_root).with_suffix(".kt")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n\n".join(parts) + "\n", encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("module", choices=["member", "mp", "pay"])
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    source_root = root / "reference" / f"yudao-module-{args.module}" / "src" / "main" / "java"
    target_root = root / "backend" / "features" / args.module / "src"
    controllers = sorted(source_root.rglob("*Controller.java"))
    for source in controllers:
        convert_file(source, source_root, target_root)
    print(f"converted={len(controllers)} module={args.module}")


if __name__ == "__main__":
    main()
