# NEXUS comparison: orders-1.0 &lt;old&gt;.jar -> orders-1.1.jar

Static analysis only. Neither artifact was executed. **At least one analysis was partial, so differences may be missing.**

## Artifacts

| | File | SHA-256 | Size (bytes) | Layout | Analysis |
|---|---|---|---|---|---|
| Old | orders-1.0 &lt;old&gt;.jar | cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd | 1000 | PLAIN_JAR | partial |
| New | orders-1.1.jar | cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd | 1000 | PLAIN_JAR | complete |

Tool: nexus 0.1.0, comparison schema 1.0

## Summary

| Item | Count |
|---|---|
| Classes added | 1 |
| Classes removed | 1 |
| Classes changed | 1 |
| Classes unchanged | 1 |
| Classes not compared (defined more than once) | 1 |
| Endpoint changes | 2 |
| Dependency changes | 4 |

## Endpoints

| Change | HTTP method | Path | Handler |
|---|---|---|---|
| REMOVED | GET | /b\|x | app.C\#b()V |
| ADDED | POST | /b\|x | app.C\#b()V |

## Dependencies

| Change | Role | Dependency | Old version | New version |
|---|---|---|---|---|
| ADDED | MANIFEST_CLASS_PATH | extra.jar |  |  |
| VERSION_CHANGED | NESTED_LIBRARY | g:core | 1.0 | 1.1 |
| REMOVED | NESTED_LIBRARY | plain.jar |  |  |
| CONTENT_CHANGED | NESTED_LIBRARY | util | 2.0 | 2.0 |

## Classes added

- app.New

## Classes removed

- app.Gone

## Classes changed

| Class | Change | Member | Signature | Detail |
|---|---|---|---|---|
| app.Changed | CHANGED | CLASS_FILE_VERSION |  | 61.0 -&gt; 65.0 |
| app.Changed | CHANGED | CLASS_MODIFIERS |  | \[public\] -&gt; \[public, final\] |
| app.Changed | CHANGED | SUPERCLASS |  | app.Base -&gt; app.Other |
| app.Changed | ADDED | INTERFACE | a.New |  |
| app.Changed | REMOVED | INTERFACE | a.Old |  |
| app.Changed | ADDED | FIELD | added:Z |  |
| app.Changed | CHANGED | FIELD | count:I | modifiers \[private\] -&gt; \[private, final\] |
| app.Changed | REMOVED | FIELD | gone:J |  |
| app.Changed | REMOVED | METHOD | drop()V |  |
| app.Changed | ADDED | METHOD | fresh(I)V |  |
| app.Changed | CHANGED | METHOD | run()V | modifiers \[public\] -&gt; \[public, static\] |
| app.Changed | CHANGED | METHOD | run()V | instruction count 5 -&gt; 9 |

## Classes not compared

- app.Twice

## Limitations

- Only what both analyses reported is compared; a partial analysis hides differences.
- Method bodies are compared by instruction count only; a change that keeps the count is not reported.
- Classes are matched by name; a class defined more than once in either artifact is not compared.
- A renamed class or member appears as one removal and one addition.
- Compiler-generated members, such as lambda bodies, may be renamed by an unrelated change.
