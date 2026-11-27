---
name: quality-pipeline
description: Esteira de qualidade do NEXUS para uma alteração de código, do baseline ao relatório com evidências.
disable-model-invocation: true
---

# Esteira de qualidade do NEXUS

Os limites e o estado de cada gate estão em `docs/QUALITY_GATE.md`. Não os reduza nem adicione supressões sem
aprovação do usuário.

1. **Baseline.** Rode `scripts/quality-gate.ps1` (ou `.sh`) com `JAVA_HOME` em um JDK 21+. Registre o código de saída
   e qualquer falha que já existia antes da sua alteração.
2. **Plano.** Escopo, critérios de aceite, riscos e testes, proporcionais ao risco da mudança.
3. **Teste primeiro** quando a mudança é comportamental: teste falhando, implementação, refatoração.
4. **Gate.** Rode o script de novo. Ele cobre compilação, testes unitários e de integração, regras de arquitetura,
   cobertura, SpotBugs com FindSecBugs e formatação.
5. **Revisão independente.** Com o gate verde, delegue ao agente `code-reviewer` o diff e os relatórios de `target/`.
   Para mudanças em `archive` ou `bytecode`, peça também a lista da Skill `binary-parser-review`.
6. **Correção.** Corrija só achados confirmados, cada um com teste. Qualquer correção invalida o gate e a revisão
   anteriores: rode ambos de novo. No máximo três ciclos; depois disso, pare e reporte `BLOCKED`.
7. **Relatório.** Arquivos alterados, comandos realmente executados com código de saída, números lidos dos
   relatórios (nunca de memória), e o estado de cada gate: `PASSED`, `FAILED`, `BLOCKED`, `SKIPPED` ou `PARTIAL`.
   Um gate obrigatório que não rodou nunca conta como aprovado.

Atualize `docs/IMPLEMENTATION_STATUS.md` com as evidências.
