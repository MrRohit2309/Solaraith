"""Static PostgreSQL parse and schema checks for the synthetic benchmark only."""
import sys
from pathlib import Path

from pglast import ast, parse_sql


def check(condition, message):
    if not condition:
        raise ValueError(message)


def validate(domain, path):
    parent, child, foreign, timestamp = {
        "library": ("items", "loans", "item_id", "due_at"),
        "telemetry": ("sensors", "readings", "sensor_id", "observed_at"),
    }[domain]
    tables = {}
    extras = {parent: [], child: []}
    try:
        statements = parse_sql(Path(path).read_text())
    except Exception as exc:
        # Do not include source text in compiler feedback.
        raise ValueError("PostgreSQL parser rejected the migration.") from exc
    for statement in statements:
        node = statement.stmt
        if isinstance(node, ast.CreateStmt):
            name = node.relation.relname
            check(node.relation.schemaname is None, "Use unqualified fixture table names.")
            check(name not in tables, "Duplicate table.")
            tables[name] = node.tableElts
        elif isinstance(node, ast.AlterTableStmt):
            check(node.relation.relname in extras and node.relation.schemaname is None, "Unexpected ALTER target.")
            for command in node.cmds:
                check(isinstance(command.def_, ast.Constraint), "Unexpected ALTER TABLE operation.")
                extras[node.relation.relname].append((command.def_, []))
        else:
            raise ValueError("Unexpected SQL outside tables and constraints.")
    check(set(tables) == {parent, child}, "Incorrect migration table set.")

    for table, types in ((parent, {"id": "uuid", "label": "text"}),
                         (child, {"id": "uuid", foreign: "uuid", timestamp: "timestamptz"})):
        elements = tables[table]
        columns = {column.colname: column for column in elements if isinstance(column, ast.ColumnDef)}
        check(set(columns) == set(types), table + " columns differ.")
        constraints = extras[table] + [(node, []) for node in elements if isinstance(node, ast.Constraint)]
        for name, datatype in types.items():
            column = columns[name]
            check(column.typeName.names[-1].sval == datatype, table + "." + name + " must be " + datatype + ".")
            constraints.extend((constraint, [name]) for constraint in column.constraints or ())

        def keys(constraint, local):
            return local or [key.sval for key in constraint.keys or ()]

        for name in types:
            check(any(node.contype.name in {"CONSTR_NOTNULL", "CONSTR_PRIMARY"} and name in keys(node, local)
                      for node, local in constraints), table + "." + name + " must be NOT NULL.")
        check(any(node.contype.name == "CONSTR_PRIMARY" and keys(node, local) == ["id"]
                  for node, local in constraints), "Missing required primary key.")
        if table == child:
            check(any(node.contype.name == "CONSTR_UNIQUE" and keys(node, local) == [foreign, timestamp]
                      for node, local in constraints), "Missing required composite unique constraint.")
            check(any(node.contype.name == "CONSTR_FOREIGN" and node.pktable.relname == parent
                      and node.pktable.schemaname is None
                      and (local or [value.sval for value in node.fk_attrs or ()]) == [foreign]
                      and [value.sval for value in node.pk_attrs or ()] in ([], ["id"])
                      for node, local in constraints), "Missing required foreign key.")


if __name__ == "__main__":
    try:
        validate(sys.argv[1], sys.argv[2])
    except ValueError as error:
        print(error, file=sys.stderr)
        sys.exit(1)
    print("PostgreSQL parser, types and constraints PASS")
