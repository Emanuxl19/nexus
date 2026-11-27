# 0006. PIT e fuzzing com mutação ficam fora do `verify`

Data: 27/11/2026. Estado: aceita.

## Contexto

O `mvn clean verify` leva 43 segundos no CI e é o comando que se roda a cada mudança. O PIT levou 2 minutos e 46
segundos só em dois pacotes. O fuzzing não tem fim natural: rende mais quanto mais tempo roda, e o resultado de uma
execução curta não é reproduzível.

## Decisão

- O PIT fica no perfil Maven `mutation`, restrito a `dev.nexus.archive` e `dev.nexus.bytecode`, com limite próprio.
- Os alvos de fuzzing ficam em `HostileInputFuzzTest`. No `verify` eles só reexecutam as sementes versionadas, o que é
  rápido e determinístico. A mutação roda com `scripts/fuzz.ps1`.
- Nenhum dos dois roda no CI.

## Consequências

- Uma mudança que enfraquece os testes dos parsers passa no `verify` e no CI. Só o PIT a acusa, e ele depende de
  alguém rodar.
- Todo achado de fuzzing precisa virar semente e teste escrito à mão; é assim que ele entra no `verify`.
- O Jazzer guarda o corpus em `.cifuzz-corpus/`, fora do Git. Enquanto a pasta existir, o `verify` local a reexecuta
  junto com as sementes, e a contagem de testes e a cobertura locais deixam de bater com as do CI.
- Se o projeto ganhar um agendamento noturno no CI, PIT e fuzzing são os primeiros candidatos a entrar nele.
