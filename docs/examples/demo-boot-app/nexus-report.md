# NEXUS report: demo-boot-app.jar

Static analysis only. The artifact was not executed.

## Artifact

| Property | Value |
|---|---|
| File | demo-boot-app.jar |
| SHA-256 | 236a4a1641c79378d3702ac9ab213c35119058ee2e4e3cc5c3e7a441fb58e521 |
| Size (bytes) | 11248 |
| Layout | SPRING_BOOT_JAR |
| Multi-release | false |
| Target Java | 21 |
| Libraries analyzed | true |
| Manifest | 4 main attributes |
| Tool | nexus 0.1.0, schema 1.0 |

## Summary

| Item | Count |
|---|---|
| Classes | 16 |
| Methods | 49 |
| Fields | 12 |
| Call references | 44 |
| Call references: DIRECT\_REFERENCE | 21 |
| Call references: VIRTUAL\_REFERENCE | 5 |
| Call references: INTERFACE\_REFERENCE | 15 |
| Call references: DYNAMIC\_SITE | 2 |
| Call references: UNRESOLVED | 1 |
| Dependencies | 6 |
| Findings | 17 |
| Diagnostics | 4 |

## Declared endpoints

Declared mappings as read from annotations, not verified runtime routes.

| HTTP method | Path | Handler | Status |
|---|---|---|---|
| GET | /contract | fixtures.web.ContractApi\#contract()Ljava/lang/String; | OBSERVED |
| ANY | /orders/any | fixtures.web.OrderController\#any()Ljava/lang/String; | OBSERVED |
| POST | /orders | fixtures.web.OrderController\#create(Ljava/lang/String;)Ljava/lang/String; | OBSERVED |
| DELETE | /orders/{id} | fixtures.web.OrderController\#delete(Ljava/lang/String;)V | OBSERVED |
| GET | /orders/{id} | fixtures.web.OrderController\#find(Ljava/lang/String;)Ljava/lang/String; | OBSERVED |
| POST | /orders/search | fixtures.web.OrderController\#search(Ljava/lang/String;)Ljava/lang/String; | OBSERVED |
| POST | /orders/query | fixtures.web.OrderController\#search(Ljava/lang/String;)Ljava/lang/String; | OBSERVED |
| GET | /orders/search | fixtures.web.OrderController\#search(Ljava/lang/String;)Ljava/lang/String; | OBSERVED |
| GET | /orders/query | fixtures.web.OrderController\#search(Ljava/lang/String;)Ljava/lang/String; | OBSERVED |
| PUT | /orders/{id} | fixtures.web.OrderController\#update(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String; | OBSERVED |
| GET |  | fixtures.web.RootController\#health()Ljava/lang/String; | OBSERVED |
| GET | \${app.status-path} | fixtures.web.RootController\#status()Ljava/lang/String; | OBSERVED |

## Technical indicators

Static observations. They do not confirm executed queries or business rules.

| Kind | Where | Line | Detail |
|---|---|---|---|
| JDBC\_CALL | fixtures.data.OrderRepository\#findCustomer(J)Ljava/lang/String;\@10 | 25 | java.sql.PreparedStatement\#executeQuery()Ljava/sql/ResultSet; |
| JDBC\_CALL | fixtures.data.OrderRepository\#findCustomer(J)Ljava/lang/String;\@3 | 23 | java.sql.Connection\#prepareStatement(Ljava/lang/String;)Ljava/sql/PreparedStatement; |
| SQL\_STRING | fixtures.data.OrderRepository\#findCustomer(J)Ljava/lang/String;\@2 | 22 | SELECT customer FROM orders WHERE id = ? |
| SQL\_STRING | fixtures.data.OrderRepository\#lookupByKey()Ljava/lang/String;\@0 | 32 | SELECT id FROM users WHERE api\_key = '&lt;redacted&gt;' AND password=&lt;redacted&gt; |
| TRANSACTIONAL\_ANNOTATION | fixtures.data.OrderRepository\#findCustomer(J)Ljava/lang/String; | unknown | org.springframework.transaction.annotation.Transactional |

## Dependencies

| Role | Name | Coordinates | Status | Source |
|---|---|---|---|---|
| EMBEDDED\_COORDINATES | demo-app | dev.nexus.fixture:demo-app:1.0.0 | OBSERVED | POM\_PROPERTIES |
| MANIFEST\_CLASS\_PATH | lib/helper-3.1.jar | unknown:helper:3.1 | INFERRED | FILE\_NAME |
| NESTED\_LIBRARY | acme-core-1.4.2.jar | com.acme:acme-core:1.4.2 | OBSERVED | POM\_PROPERTIES |
| NESTED\_LIBRARY | legacy.jar | unknown:unknown:unknown | UNKNOWN | NONE |
| NESTED\_LIBRARY | log4j-1.2-api-2.20.0.jar | unknown:unknown:unknown | UNKNOWN | NONE |
| NESTED\_LIBRARY | plain-utils-2.0.1.jar | unknown:plain-utils:2.0.1 | INFERRED | FILE\_NAME |

Referenced packages not defined in the analyzed classes: 12 (3 outside java.* and jdk.*). See the JSON report for the list.

## Classes

| Class | Origin | Release | Class file version | Fields | Methods | Entry |
|---|---|---|---|---|---|---|
| fixtures.calls.CallKinds | APPLICATION | base | 65.0 | 0 | 9 | BOOT-INF/classes/fixtures/calls/CallKinds.class |
| fixtures.data.OrderRepository | APPLICATION | base | 65.0 | 2 | 5 | BOOT-INF/classes/fixtures/data/OrderRepository.class |
| fixtures.hazard.SideEffect | APPLICATION | base | 65.0 | 1 | 3 | BOOT-INF/classes/fixtures/hazard/SideEffect.class |
| fixtures.simple.Circle | APPLICATION | base | 65.0 | 3 | 9 | BOOT-INF/classes/fixtures/simple/Circle.class |
| fixtures.simple.Shape | APPLICATION | base | 65.0 | 0 | 2 | BOOT-INF/classes/fixtures/simple/Shape.class |
| fixtures.simple.ShapeRegistry | APPLICATION | base | 65.0 | 1 | 5 | BOOT-INF/classes/fixtures/simple/ShapeRegistry.class |
| fixtures.web.AuditedGet | APPLICATION | base | 65.0 | 0 | 1 | BOOT-INF/classes/fixtures/web/AuditedGet.class |
| fixtures.web.ConflictController | APPLICATION | base | 65.0 | 0 | 3 | BOOT-INF/classes/fixtures/web/ConflictController.class |
| fixtures.web.ContractApi | APPLICATION | base | 65.0 | 0 | 1 | BOOT-INF/classes/fixtures/web/ContractApi.class |
| fixtures.web.OrderController | APPLICATION | base | 65.0 | 0 | 8 | BOOT-INF/classes/fixtures/web/OrderController.class |
| fixtures.web.RootController | APPLICATION | base | 65.0 | 0 | 3 | BOOT-INF/classes/fixtures/web/RootController.class |
| com.acme.core.Engine | LIBRARY | base | 61.0 | 1 | 0 | BOOT-INF/lib/acme-core-1.4.2.jar\!/com/acme/core/Engine.class |
| org.legacy.Old | LIBRARY | base | 61.0 | 1 | 0 | BOOT-INF/lib/legacy.jar\!/org/legacy/Old.class |
| org.bridge.Api | LIBRARY | base | 61.0 | 1 | 0 | BOOT-INF/lib/log4j-1.2-api-2.20.0.jar\!/org/bridge/Api.class |
| org.plain.Utils | LIBRARY | base | 61.0 | 1 | 0 | BOOT-INF/lib/plain-utils-2.0.1.jar\!/org/plain/Utils.class |
| org.springframework.boot.loader.launch.JarLauncher | CONTAINER_ROOT | base | 61.0 | 1 | 0 | org/springframework/boot/loader/launch/JarLauncher.class |

## Diagnostics

| Severity | Code | Entry | Message |
|---|---|---|---|
| WARNING | COMPOSED\_MAPPING\_UNSUPPORTED | BOOT-INF/classes/fixtures/web/ConflictController.class | method fixtures.web.ConflictController\#audited()Ljava/lang/String; uses a custom annotation that is itself a request mapping; composed annotations are not resolved |
| WARNING | MAPPING\_ALIAS\_CONFLICT | BOOT-INF/classes/fixtures/web/ConflictController.class | method fixtures.web.ConflictController\#conflicting()Ljava/lang/String; declares different 'value' and 'path'; no endpoint is reported |
| WARNING | MAPPING\_ON\_ABSTRACT\_TYPE | BOOT-INF/classes/fixtures/web/ContractApi.class | mappings are declared on interface or abstract type fixtures.web.ContractApi; they are reported on that type and inheritance by implementing classes is not resolved |
| WARNING | MAPPING\_PLACEHOLDER\_UNRESOLVED | BOOT-INF/classes/fixtures/web/RootController.class | mapping of fixtures.web.RootController\#status()Ljava/lang/String; contains a placeholder; the declared text is reported unresolved |

## Limitations

- The artifact is never executed; results describe class files and archive metadata only.
- Original source code is not reconstructed.
- Call references are symbolic. Virtual dispatch, reflection, dependency injection, proxies and invokedynamic targets are not resolved, and the type hierarchy is not walked.
- Declared request mappings are not proof of routes exposed at run time.
- SQL strings, JDBC/JPA references and transactional annotations are static indicators, not confirmed behaviour or business rules.
- Dependency coordinates are reported as declared or inferred; no vulnerability data is attached.
- ZIP entries are read from local file headers; only the entry count is checked against the central directory, and ZIP64 archives are not checked. The hash and the scan read the file separately.
- WAR, AAR, JMOD and module descriptors are not supported layouts.
- The time budget is cooperative and is not a sandbox.
