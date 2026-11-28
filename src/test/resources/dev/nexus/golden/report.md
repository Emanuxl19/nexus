# NEXUS report: orders &lt;1.0&gt;.jar

Static analysis only. The artifact was not executed. **This result is partial; see Diagnostics.**

## Artifact

| Property | Value |
|---|---|
| File | orders &lt;1.0&gt;.jar |
| SHA-256 | abababababababababababababababababababababababababababababababab |
| Size (bytes) | 12345 |
| Layout | SPRING_BOOT_JAR |
| Multi-release | true |
| Target Java | 17 |
| Libraries analyzed | true |
| Manifest | 2 main attributes |
| Tool | nexus 0.2.0, schema 1.1 |

## Summary

| Item | Count |
|---|---|
| Classes | 2 |
| Methods | 4 |
| Fields | 1 |
| Call references | 5 |
| Call references: DIRECT\_REFERENCE | 1 |
| Call references: VIRTUAL\_REFERENCE | 1 |
| Call references: INTERFACE\_REFERENCE | 1 |
| Call references: DYNAMIC\_SITE | 1 |
| Call references: UNRESOLVED | 1 |
| Dependencies | 3 |
| Findings | 4 |
| Diagnostics | 3 |

## Declared endpoints

Declared mappings as read from annotations, not verified runtime routes.

| HTTP method | Path | Handler | Status |
|---|---|---|---|
| GET | /orders/{id} | app.Orders\#find(J)Lapp/Order; | OBSERVED |

## Technical indicators

Static observations. They do not confirm executed queries or business rules.

| Kind | Where | Line | Detail |
|---|---|---|---|
| SQL\_STRING | app.Orders\#find(J)Lapp/Order;\@2 | 43 | select \* from orders where id = &lt;redacted&gt; \| \`x\` |
| JDBC\_CALL | app.Orders\#find(J)Lapp/Order;\@3 | 44 | java.sql.Statement\#executeQuery(Ljava/lang/String;)Ljava/sql/ResultSet; |
| TRANSACTIONAL\_ANNOTATION | app.Orders | unknown | jakarta.transaction.Transactional |

## Dependencies

| Role | Name | Coordinates | Status | Source |
|---|---|---|---|---|
| EMBEDDED\_COORDINATES | orders | app:orders:1.0 | OBSERVED | POM\_PROPERTIES |
| MANIFEST\_CLASS\_PATH | extra.jar | unknown:unknown:unknown | UNKNOWN | FILE\_NAME |
| NESTED\_LIBRARY | data-1.0.jar | unknown:data:1.0 | INFERRED | FILE\_NAME |

Referenced packages not defined in the analyzed classes: 2 (1 outside java.* and jdk.*). See the JSON report for the list.

## Classes

| Class | Origin | Release | Class file version | Fields | Methods | Entry |
|---|---|---|---|---|---|---|
| app.Orders | APPLICATION | 17 | 61.0 | 1 | 2 | BOOT-INF/classes/app/Orders.class |
| app.Repo | LIBRARY | base | 52.3 | 0 | 2 | BOOT-INF/lib/data-1.0.jar\!/app/Repo.class |

## Diagnostics

| Severity | Code | Entry | Message |
|---|---|---|---|
| ERROR | CLASS\_PARSE\_FAILED | BOOT-INF/classes/app/Broken.class | class file is malformed (EOF)\\u000Asecond line \| \`tick\` |
| INFO | MODULE\_DESCRIPTOR\_NOT\_ANALYZED | unknown | 1 module-info.class entries were found |
| WARNING | UNSUPPORTED\_LAYOUT | unknown | WEB-INF entries found &lt;script&gt;alert(1)&lt;/script&gt; |

## Limitations

- The artifact is never executed.
- Original source code is not reconstructed.
