"""Generate a Kotlin model-layer first pass from the reference Java sources.

This is intentionally limited to DTO/VO/DO/API/enums.  Services, controllers,
and MyBatis mappers require semantic rewrites and are handled separately.
"""

from __future__ import annotations

import argparse
import re
from pathlib import Path
from typing import Iterable

import javalang
from javalang.tree import (
    Annotation,
    BasicType,
    ClassDeclaration,
    ClassReference,
    ClassCreator,
    ElementArrayValue,
    ElementValuePair,
    EnumDeclaration,
    InterfaceDeclaration,
    Literal,
    MemberReference,
    MethodDeclaration,
    ReferenceType,
    VariableDeclarator,
)


WRAPPER_TYPES = {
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
}

DROP_IMPORT_PREFIXES = (
    "lombok.",
    "com.baomidou.",
    "cn.hutool.",
    "org.mapstruct.",
    "org.apache.ibatis.",
)

ANNOTATION_FIELD_TARGETS = {
    "NotNull",
    "NotEmpty",
    "NotBlank",
    "Size",
    "Length",
    "Pattern",
    "Min",
    "Max",
    "Positive",
    "PositiveOrZero",
    "Negative",
    "NegativeOrZero",
    "AssertTrue",
    "AssertFalse",
    "Email",
    "Mobile",
    "InEnum",
    "Schema",
    "ExcelProperty",
    "ExcelIgnore",
    "ExcelIgnoreUnannotated",
    "JsonFormat",
    "JsonProperty",
}


def render_type(node, *, do_type: bool = False) -> str:
    if node is None:
        return "Any"
    if isinstance(node, BasicType):
        name = node.name
        if name == "void":
            return "Unit"
        name = {"int": "Int", "long": "Long", "boolean": "Boolean", "double": "Double", "float": "Float", "short": "Short", "byte": "Byte", "char": "Char"}.get(name, name)
        for _ in (getattr(node, "dimensions", None) or []):
            name = f"Array<{name}>"
        return name
    if isinstance(node, ReferenceType):
        name = node.name
        name = WRAPPER_TYPES.get(name, name)
        if node.arguments:
            args = []
            for arg in node.arguments:
                if getattr(arg, "type", None) is not None:
                    args.append(render_type(arg.type, do_type=do_type))
                elif getattr(arg, "pattern_type", None) == "?":
                    args.append("*")
                else:
                    args.append("Any?")
            name += "<" + ", ".join(args) + ">"
        if node.sub_type:
            name += "." + render_type(node.sub_type, do_type=do_type)
        dimensions = getattr(node, "dimensions", None) or []
        for _ in dimensions:
            name = f"Array<{name}>"
        return name
    return str(node)


def render_expr(node) -> str:
    if node is None:
        return ""
    if isinstance(node, Literal):
        return "".join(getattr(node, "prefix_operators", []) or []) + node.value
    if isinstance(node, MemberReference):
        prefix = f"{node.qualifier}." if node.qualifier else ""
        return prefix + node.member
    if isinstance(node, ClassReference):
        return render_type(node.type) + "::class"
    if isinstance(node, ClassCreator):
        return f"{render_type(node.type)}(" + ", ".join(render_expr(v) for v in node.arguments) + ")"
    if isinstance(node, ElementArrayValue):
        return "[" + ", ".join(render_expr(v) for v in node.values) + "]"
    if isinstance(node, ElementValuePair):
        return f"{node.name} = {render_expr(node.value)}"
    if isinstance(node, Annotation):
        return render_annotation(node)
    if hasattr(node, "member"):
        return str(node.member)
    return str(node)


def render_annotation_value(name: str, value) -> str:
    """Render Java annotation values using Kotlin's array syntax where needed."""
    rendered = render_expr(value)
    if name == "groups" and isinstance(value, (ClassReference, Literal)):
        # Bean Validation groups and FastExcel's `value` are varargs in Java.
        return "[" + rendered + "]"
    return rendered


def render_annotation(annotation: Annotation, *, field: bool = False) -> str:
    name = annotation.name.split(".")[-1]
    prefix = "@field:" if field and name in ANNOTATION_FIELD_TARGETS else "@"
    if annotation.element is None:
        return prefix + annotation.name
    if name == "ExcelProperty" and isinstance(annotation.element, list):
        # FastExcel exposes a Java vararg `value`; Kotlin accepts the first
        # header positionally, while named `value = [...]` is not accepted by
        # all compiler versions. Keep converter and other attributes named.
        pairs = [v for v in annotation.element if isinstance(v, ElementValuePair)]
        value_pair = next((v for v in pairs if v.name == "value"), None)
        other_pairs = [v for v in pairs if v.name != "value"]
        values = []
        if value_pair is not None:
            values.append(render_expr(value_pair.value))
        values.extend(
            f"{v.name} = {render_annotation_value(v.name, v.value)}" for v in other_pairs
        )
        values = ", ".join(values)
    elif isinstance(annotation.element, list):
        rendered_values = []
        for value in annotation.element:
            if isinstance(value, ElementValuePair):
                rendered_values.append(
                    f"{value.name} = {render_annotation_value(value.name, value.value)}"
                )
            else:
                rendered_values.append(render_expr(value))
        values = ", ".join(rendered_values)
    else:
        if name == "ExcelProperty" and isinstance(annotation.element, Literal):
            values = render_expr(annotation.element)
        else:
            values = render_annotation_value(getattr(annotation.element, "name", ""), annotation.element)
        if isinstance(annotation.element, ElementValuePair):
            values = f"{annotation.element.name} = {render_annotation_value(annotation.element.name, annotation.element.value)}"
    return f"{prefix}{annotation.name}({values})"


def clean_imports(imports: Iterable[str], *, do_type: bool) -> list[str]:
    result: list[str] = []
    for imp in imports:
        if imp == "im.hikaru.ruoyi.framework.common.util.object.ObjectUtils":
            imp = "im.hikaru.ruoyi.framework.common.util.obj.ObjectUtils"
        if imp == "lombok" or any(imp.startswith(prefix) for prefix in DROP_IMPORT_PREFIXES):
            continue
        if imp == "im.hikaru.ruoyi.framework.mybatis.core.type.LongListTypeHandler":
            continue
        if imp.startswith("java.util."):
            continue
        if imp == "java.time.LocalDateTime" and do_type:
            continue
        if imp == "im.hikaru.ruoyi.framework.mybatis.core.dataobject.BaseDO":
            continue
        if imp == "im.hikaru.ruoyi.framework.tenant.core.db.TenantBaseDO" and not do_type:
            continue
        result.append(imp)
    if do_type:
        result.append("kotlinx.datetime.LocalDateTime")
    return sorted(set(result))


def class_annotations(annotations: list[Annotation]) -> list[str]:
    result = []
    for annotation in annotations:
        if annotation.name.split(".")[-1] in {"Data", "Getter", "Setter", "Builder", "NoArgsConstructor", "AllArgsConstructor", "RequiredArgsConstructor", "EqualsAndHashCode", "ToString", "Slf4j", "UtilityClass", "TableName", "TableId", "TableField", "KeySequence"}:
            continue
        result.append(render_annotation(annotation))
    return result


def field_annotations(field) -> list[str]:
    result = []
    for annotation in getattr(field, "annotations", []) or []:
        name = annotation.name.split(".")[-1]
        if name in {"TableId", "TableField", "KeySequence", "TableName"}:
            continue
        result.append(render_annotation(annotation, field=True))
    return result


def is_do(path: Path) -> bool:
    return "\\dal\\dataobject\\" in str(path) or "/dal/dataobject/" in str(path)


def superclass_name(typ) -> str | None:
    ext = getattr(typ, "extends", None)
    if ext is None:
        return None
    return getattr(ext, "name", None) or str(ext)


def is_model_file(path: Path) -> bool:
    text = str(path).replace("\\", "/")
    return (
        "/controller/" in text and "/vo/" in text
        or "/api/" in text and ("/dto/" in text or text.endswith("Api.java") or "/message/" in text)
        or "/dal/dataobject/" in text
        or "/service/" in text and "/bo/" in text
        or "/framework/pay/core/client/dto/" in text
        or "/enums/" in text
    )


def render_method_signature(method: MethodDeclaration, *, do_type: bool) -> str:
    ret = render_type(method.return_type, do_type=do_type) if method.return_type else "Unit"
    params = []
    for parameter in method.parameters:
        ptype = render_type(parameter.type, do_type=do_type)
        if getattr(parameter, "varargs", False):
            ptype = "vararg " + ptype
        params.append(f"{parameter.name}: {ptype}")
    return f"fun {method.name}({', '.join(params)}): {ret}"


def render_enum(typ: EnumDeclaration, imports: list[str]) -> str:
    fields = []
    for member in typ.body.declarations:
        if hasattr(member, "declarators") and "final" in (member.modifiers or set()):
            for d in member.declarators:
                # Kotlin Enum already exposes Enum.name, so Java enums commonly using
                # a display `name` field need a distinct source-level property.
                name = "displayName" if d.name == "name" else d.name
                fields.append((name, render_type(member.type)))
    constructor = ""
    if fields:
        constructor = "(" + ", ".join(f"val {name}: {ftype}" for name, ftype in fields) + ")"
    lines = [f"enum class {typ.name}{constructor} {{"]
    constants = []
    for c in typ.body.constants:
        args = getattr(c, "arguments", None) or []
        constants.append(f"    {c.name}" + ("(" + ", ".join(render_expr(a) for a in args) + ")" if args else ""))
    if constants:
        lines.append(",\n".join(constants) + ";")
    method_names = {m.name for m in typ.body.declarations if isinstance(m, MethodDeclaration)}
    if "getByType" in method_names and any(name == "type" for name, _ in fields):
        lines.extend([
            "",
            "    companion object {",
            f"        fun getByType(type: Int?): {typ.name}? = entries.firstOrNull {{ it.type == type }}",
            "    }",
        ])
    lines.append("}")
    return "\n".join(lines)


def render_interface(typ: InterfaceDeclaration, imports: list[str]) -> str:
    fields = [m for m in typ.body if hasattr(m, "declarators")]
    methods = [m for m in typ.body if isinstance(m, MethodDeclaration)]
    if fields and not methods:
        lines = [f"object {typ.name} {{"]
        for field in fields:
            for declarator in field.declarators:
                value = render_expr(declarator.initializer)
                keyword = "const val" if render_type(field.type) in {"String", "Int", "Long", "Boolean", "Double"} else "val"
                lines.append(f"    {keyword} {declarator.name} = {value}")
        lines.append("}")
        return "\n".join(lines)
    extends = ""
    if getattr(typ, "extends", None):
        ext = typ.extends if isinstance(typ.extends, list) else [typ.extends]
        extends = " : " + ", ".join(render_type(e) for e in ext)
    lines = [f"interface {typ.name}{extends} {{"]
    for member in methods:
        lines.append("    " + render_method_signature(member, do_type=False))
    lines.append("}")
    return "\n".join(lines)


def render_class(typ: ClassDeclaration, *, do_type: bool, open_names: set[str]) -> str:
    parent = superclass_name(typ)
    if do_type:
        parent = "TenantBaseDO" if parent == "TenantBaseDO" else "BaseEntity"
    head = "open " if typ.name in open_names else ""
    head += "class " + typ.name
    if parent:
        head += f" : {parent}" if do_type else f" : {parent}()"
    lines = class_annotations(typ.annotations) + [head + " {"]
    seen = set()
    for member in typ.body:
        if not hasattr(member, "declarators"):
            continue
        if "static" in (getattr(member, "modifiers", set()) or set()):
            continue
        ftype = render_type(member.type, do_type=do_type) + "?"
        for declarator in member.declarators:
            if do_type and declarator.name in {"createTime", "updateTime", "creator", "updater", "deleted", "tenantId"}:
                seen.add(declarator.name)
                continue
            lines.extend("    " + a for a in field_annotations(member))
            lines.append(f"    var {declarator.name}: {ftype} = null")
    for nested in (m for m in typ.body if isinstance(m, ClassDeclaration)):
        if any(isinstance(m, (MethodDeclaration,)) for m in nested.body):
            continue
        nested_text = render_class(nested, do_type=False, open_names=open_names)
        lines.append("")
        lines.extend("    " + line if line else "" for line in nested_text.splitlines())
    if do_type:
        audit = [
            ("createTime", "LocalDateTime?", "null"),
            ("updateTime", "LocalDateTime?", "null"),
            ("creator", "String?", "null"),
            ("updater", "String?", "null"),
            ("deleted", "Boolean", "false"),
        ]
        if parent == "TenantBaseDO":
            audit.append(("tenantId", "Long?", "null"))
        for name, ftype, default in audit:
            if name not in seen:
                lines.append(f"    override var {name}: {ftype} = {default}")
    lines.append("}")
    return "\n".join(lines)


def render_file(source: Path, target: Path, open_names: set[str]) -> None:
    text = source.read_text(encoding="utf-8-sig")
    tree = javalang.parse.parse(text)
    if not tree.types:
        return
    typ = tree.types[0]
    package = tree.package.name if tree.package else None
    do_type = is_do(source)
    imports = clean_imports([imp.path + (".*" if imp.wildcard else "") for imp in tree.imports], do_type=do_type)
    if do_type:
        imports.append("im.hikaru.ruoyi.framework.mybatis.core.dataobject.BaseEntity")
        if any(superclass_name(t) == "TenantBaseDO" for t in tree.types):
            imports.append("im.hikaru.ruoyi.framework.tenant.core.db.TenantBaseDO")
    # Java's LocalDateTime is retained for web/API models.
    if not do_type and any("LocalDateTime" in str(getattr(m, "type", "")) for m in getattr(typ, "body", [])):
        imports.append("java.time.LocalDateTime")
    imports = sorted(set(imports))
    body = ""
    if isinstance(typ, EnumDeclaration):
        body = render_enum(typ, imports)
    elif isinstance(typ, InterfaceDeclaration):
        # ErrorCodeConstants is a constants holder rather than a callable API.
        if typ.name.endswith("ErrorCodeConstants"):
            vals = []
            for member in typ.body:
                if hasattr(member, "declarators"):
                    for d in member.declarators:
                        init = render_expr(d.initializer)
                        vals.append(f"    val {d.name} = {init}")
            body = "object " + typ.name + " {\n" + "\n".join(vals) + "\n}"
        else:
            body = render_interface(typ, imports)
    elif isinstance(typ, ClassDeclaration):
            body = render_class(typ, do_type=do_type, open_names=open_names)
    else:
        return
    out = []
    if package:
        out.append(f"package {package}")
    if imports:
        out.append("\n".join(f"import {imp}" for imp in imports))
    out.append(body)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n\n".join(out) + "\n", encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("module")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    source_root = root / "reference" / f"yudao-module-{args.module}" / "src" / "main" / "java"
    target_root = root / "backend" / "features" / args.module / "src"
    files = [p for p in source_root.rglob("*.java") if is_model_file(p)]
    names = set()
    for p in files:
        try:
            tree = javalang.parse.parse(p.read_text(encoding="utf-8-sig"))
            for typ in tree.types:
                if isinstance(typ, ClassDeclaration):
                    names.add(typ.name)
        except Exception:
            pass
    open_names = set()
    for p in files:
        try:
            tree = javalang.parse.parse(p.read_text(encoding="utf-8-sig"))
            for typ in tree.types:
                parent = superclass_name(typ)
                if parent in names:
                    open_names.add(parent)
        except Exception:
            pass
    converted = 0
    for source in files:
        rel = source.relative_to(source_root).with_suffix(".kt")
        try:
            render_file(source, target_root / rel, open_names)
            converted += 1
        except Exception as exc:
            print(f"SKIP {source}: {type(exc).__name__}: {exc}")
    print(f"converted={converted} candidates={len(files)}")


if __name__ == "__main__":
    main()
