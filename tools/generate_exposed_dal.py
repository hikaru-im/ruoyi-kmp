"""Generate explicit Exposed tables and baseline DAOs for migrated modules.

The source of truth is the reference Java data object. Generated DAOs use
field-by-field mapping and preserve audit, logical-delete and tenant columns.
Module-specific mapper methods are added manually after this baseline pass.
"""

from __future__ import annotations

import argparse
import re
from dataclasses import dataclass
from pathlib import Path

import javalang
from javalang.tree import ElementValuePair, Literal, ReferenceType


ROOT = Path(__file__).resolve().parents[1]


@dataclass(frozen=True)
class Field:
    name: str
    kotlin_type: str

    @property
    def column_name(self) -> str:
        return re.sub(r"(?<!^)(?=[A-Z])", "_", self.name).lower()


@dataclass(frozen=True)
class Model:
    module: str
    package: str
    class_name: str
    table_name: str
    sequence_name: str
    mapper_package: str
    tenant: bool
    fields: tuple[Field, ...]

    @property
    def table_class(self) -> str:
        return self.class_name.removesuffix("DO") + "Table"

    @property
    def dao_class(self) -> str:
        return self.class_name.removesuffix("DO") + "Dao"


def literal_value(value) -> str | None:
    if isinstance(value, Literal):
        return value.value.strip('"')
    return None


def annotation_value(annotation, name: str = "value") -> str | None:
    element = annotation.element
    if isinstance(element, Literal):
        return literal_value(element)
    if isinstance(element, list):
        for item in element:
            if isinstance(item, ElementValuePair) and item.name == name:
                return literal_value(item.value)
    if isinstance(element, ElementValuePair) and element.name == name:
        return literal_value(element.value)
    return None


def render_type(node) -> str:
    if node is None:
        return "Any"
    name = getattr(node, "name", str(node))
    name = {
        "Integer": "Int",
        "Long": "Long",
        "Boolean": "Boolean",
        "Double": "Double",
        "String": "String",
    }.get(name, name)
    arguments = getattr(node, "arguments", None) or []
    if arguments:
        rendered = []
        for argument in arguments:
            argument_type = getattr(argument, "type", None)
            rendered.append(render_type(argument_type) if argument_type is not None else "*")
        name += "<" + ", ".join(rendered) + ">"
    sub_type = getattr(node, "sub_type", None)
    if sub_type is not None:
        name += "." + render_type(sub_type)
    return name


def parse_model(module: str, source: Path, source_root: Path) -> Model:
    tree = javalang.parse.parse(source.read_text(encoding="utf-8-sig"))
    typ = tree.types[0]
    table_annotation = next(a for a in typ.annotations if a.name.split(".")[-1] == "TableName")
    table_name = annotation_value(table_annotation)
    if not table_name:
        raise ValueError(f"Missing table name: {source}")
    sequence_annotation = next(
        (a for a in typ.annotations if a.name.split(".")[-1] == "KeySequence"),
        None,
    )
    sequence_name = annotation_value(sequence_annotation) if sequence_annotation else f"{table_name}_seq"
    fields: list[Field] = []
    for declaration in typ.fields:
        if "static" in (declaration.modifiers or set()):
            continue
        kotlin_type = render_type(declaration.type)
        for variable in declaration.declarators:
            fields.append(Field(variable.name, kotlin_type))
    relative = source.relative_to(source_root)
    domain = relative.parts[-2]
    mapper_package = f"im.hikaru.ruoyi.module.{module}.dal.mysql.{domain}"
    extends = getattr(typ, "extends", None)
    tenant = getattr(extends, "name", "") == "TenantBaseDO"
    return Model(
        module=module,
        package=tree.package.name,
        class_name=typ.name,
        table_name=table_name,
        sequence_name=sequence_name or f"{table_name}_seq",
        mapper_package=mapper_package,
        tenant=tenant,
        fields=tuple(fields),
    )


def string_length(field: Field) -> int:
    name = field.name.lower()
    if "config" in name:
        return 10240
    if name in {"content", "body", "description", "response", "remark", "mark", "example"}:
        return 2048
    if "notifydata" in name or "extras" in name or "packageinfo" in name:
        return 4096
    if "url" in name or "keycontent" in name or "privatekey" in name or "certificate" in name:
        return 2048
    if name in {"mobile"}:
        return 32
    if name in {"password"}:
        return 100
    if name.endswith("code") or name.endswith("no") or name.endswith("id") or name == "type":
        return 128
    return 255


def column_expression(field: Field) -> tuple[str, set[str]]:
    column = field.column_name
    typ = field.kotlin_type
    imports: set[str] = set()
    if typ == "String":
        return f'varchar("{column}", {string_length(field)}).nullable()', imports
    if typ == "Int":
        return f'integer("{column}").nullable()', imports
    if typ == "Long":
        return f'long("{column}").nullable()', imports
    if typ == "Boolean":
        imports.add("im.hikaru.ruoyi.framework.mybatis.core.type.smallIntBoolean")
        return f'smallIntBoolean("{column}").nullable()', imports
    if typ == "Double":
        return f'double("{column}").nullable()', imports
    if typ == "LocalDateTime":
        imports.add("org.jetbrains.exposed.v1.datetime.datetime")
        return f'datetime("{column}").nullable()', imports
    if typ == "List<Long>":
        imports.add("im.hikaru.ruoyi.framework.mybatis.core.type.longList")
        return f'longList("{column}", 1024).nullable()', imports
    if typ == "List<String>":
        imports.add("im.hikaru.ruoyi.framework.mybatis.core.type.stringList")
        return f'stringList("{column}", 2048).nullable()', imports
    if typ == "Map<String, String>":
        imports.add("im.hikaru.ruoyi.framework.mybatis.core.type.jsonStringMap")
        return f'jsonStringMap("{column}", 4096).nullable()', imports
    if typ in {"List<Article>", "List<MpMessageDO.Article>"}:
        imports.add("im.hikaru.ruoyi.framework.mybatis.core.type.jsonList")
        imports.add("im.hikaru.ruoyi.module.mp.dal.dataobject.message.MpMessageDO")
        return f'jsonList("{column}", MpMessageDO.Article::class.java, 8192).nullable()', imports
    if typ == "PayClientConfig":
        imports.add("im.hikaru.ruoyi.framework.mybatis.core.type.jsonObject")
        imports.add("im.hikaru.ruoyi.module.pay.framework.pay.core.client.PayClientConfig")
        return f'jsonObject("{column}", PayClientConfig::class.java, 10240).nullable()', imports
    raise ValueError(f"Unsupported field type {typ} for {field.name}")


def render_table(model: Model) -> str:
    imports = {"im.hikaru.ruoyi.framework.mybatis.core.dataobject.BaseTable"}
    lines = [f'object {model.table_class} : BaseTable("{model.table_name}") {{']
    for field in model.fields:
        if field.name == "id":
            lines.append(f'    val id = long("id").autoIncrement("{model.sequence_name}")')
            continue
        expression, field_imports = column_expression(field)
        imports.update(field_imports)
        lines.append(f"    val {field.name} = {expression}")
    if model.tenant:
        lines.append('    val tenantId = long("tenant_id")')
    lines.append("    override val primaryKey = PrimaryKey(id)")
    lines.append("}")
    return (
        f"package {model.mapper_package}\n\n"
        + "\n".join(f"import {item}" for item in sorted(imports))
        + "\n\n"
        + "\n".join(lines)
        + "\n"
    )


def render_dao(model: Model) -> str:
    table = model.table_class
    entity = model.class_name
    imports = {
        "im.hikaru.ruoyi.framework.mybatis.core.handler.DefaultDBFieldHandler",
        "im.hikaru.ruoyi.framework.mybatis.core.mapper.selectAll",
        "im.hikaru.ruoyi.framework.mybatis.core.mapper.update",
        f"{model.package}.{entity}",
        "org.jetbrains.exposed.v1.core.Op",
        "org.jetbrains.exposed.v1.core.ResultRow",
        "org.jetbrains.exposed.v1.core.compoundAnd",
        "org.jetbrains.exposed.v1.core.eq",
        "org.jetbrains.exposed.v1.core.inList",
        "org.jetbrains.exposed.v1.jdbc.insert",
        "org.jetbrains.exposed.v1.jdbc.transactions.transaction",
    }
    if model.tenant:
        imports.add("im.hikaru.ruoyi.framework.tenant.core.context.TenantContextHolder")
    fields = [field for field in model.fields if field.name != "id"]
    lines = [f"object {model.dao_class} {{"]
    lines.append(
        f"    fun selectById(id: Long): {entity}? = transaction {{ {table}.selectAll().where {{ conditions({table}.id eq id) }}.singleOrNull()?.let(::toEntity) }}"
    )
    lines.append(
        f"    fun selectByIds(ids: Collection<Long>): List<{entity}> = if (ids.isEmpty()) emptyList() else transaction {{ {table}.selectAll().where {{ conditions({table}.id inList ids) }}.map(::toEntity) }}"
    )
    lines.append(
        f"    fun selectList(): List<{entity}> = transaction {{ {table}.selectAll().where {{ conditions() }}.map(::toEntity) }}"
    )
    lines.append(
        f"    fun selectCount(): Long = transaction {{ {table}.selectAll().where {{ conditions() }}.count() }}"
    )
    lines.append(f"    fun insert(entity: {entity}): Long {{")
    lines.append("        DefaultDBFieldHandler.fillOnInsert(entity)")
    lines.append(f"        val id = transaction {{ {table}.insert {{")
    for field in fields:
        lines.append(f"            it[{table}.{field.name}] = entity.{field.name}")
    if model.tenant:
        lines.append(f"            it[{table}.tenantId] = entity.tenantId ?: TenantContextHolder.getTenantId() ?: 0L")
    lines.extend(
        [
            f"            it[{table}.creator] = entity.creator",
            f"            it[{table}.updater] = entity.updater",
            f"            it[{table}.createTime] = requireNotNull(entity.createTime)",
            f"            it[{table}.updateTime] = requireNotNull(entity.updateTime)",
            f"        }}.get({table}.id) }}",
            "        entity.id = id",
            "        return id",
            "    }",
        ]
    )
    lines.append(f"    fun updateById(entity: {entity}): Int {{")
    lines.append("        DefaultDBFieldHandler.fillOnUpdate(entity)")
    lines.append("        val id = requireNotNull(entity.id)")
    lines.append(f"        return transaction {{ {table}.update(where = {{ conditions({table}.id eq id) }}) {{")
    for field in fields:
        lines.append(f"            entity.{field.name}?.let {{ value -> it[{table}.{field.name}] = value }}")
    lines.extend(
        [
            f"            entity.updater?.let {{ value -> it[{table}.updater] = value }}",
            f"            it[{table}.updateTime] = requireNotNull(entity.updateTime)",
            "        } }",
            "    }",
            f"    fun deleteById(id: Long): Int = transaction {{ {table}.update(where = {{ conditions({table}.id eq id) }}) {{ it[{table}.deleted] = true }} }}",
            f"    fun deleteByIds(ids: Collection<Long>): Int = if (ids.isEmpty()) 0 else transaction {{ {table}.update(where = {{ conditions({table}.id inList ids) }}) {{ it[{table}.deleted] = true }} }}",
            "    private fun conditions(vararg extra: Op<Boolean>): Op<Boolean> {",
            f"        val ops = mutableListOf<Op<Boolean>>({table}.deleted eq false)",
        ]
    )
    if model.tenant:
        lines.append(
            f"        if (!TenantContextHolder.isIgnore()) TenantContextHolder.getTenantId()?.let {{ ops += {table}.tenantId eq it }}"
        )
    lines.extend(["        ops += extra", "        return ops.compoundAnd()", "    }"])
    lines.append(f"    internal fun toEntity(row: ResultRow) = {entity}().apply {{")
    for field in model.fields:
        lines.append(f"        {field.name} = row[{table}.{field.name}]")
    lines.extend(
        [
            f"        creator = row[{table}.creator]",
            f"        createTime = row[{table}.createTime]",
            f"        updater = row[{table}.updater]",
            f"        updateTime = row[{table}.updateTime]",
            f"        deleted = row[{table}.deleted]",
        ]
    )
    if model.tenant:
        lines.append(f"        tenantId = row[{table}.tenantId]")
    lines.extend(["    }", "}"])
    return (
        f"package {model.mapper_package}\n\n"
        + "\n".join(f"import {item}" for item in sorted(imports))
        + "\n\n"
        + "\n".join(lines)
        + "\n"
    )


def generate(module: str) -> int:
    source_root = ROOT / "reference" / f"yudao-module-{module}" / "src" / "main" / "java"
    target_root = ROOT / "backend" / "features" / module / "src"
    sources = sorted(source_root.rglob("*.java"))
    sources = [source for source in sources if "/dal/dataobject/" in source.as_posix()]
    count = 0
    for source in sources:
        model = parse_model(module, source, source_root)
        relative_package = Path(*model.mapper_package.split("."))
        target_dir = target_root / relative_package
        target_dir.mkdir(parents=True, exist_ok=True)
        (target_dir / f"{model.table_class}.kt").write_text(render_table(model), encoding="utf-8")
        (target_dir / f"{model.dao_class}.kt").write_text(render_dao(model), encoding="utf-8")
        count += 1
    return count


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("modules", nargs="+", choices=["member", "mp", "pay"])
    args = parser.parse_args()
    for module in args.modules:
        print(f"{module}: generated {generate(module)} table/dao pairs")


if __name__ == "__main__":
    main()
