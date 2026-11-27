# Arquitetura e decisões técnicas

## Estrutura inicial
Um repositório Maven, um módulo de produção no MVP (packages separados), um artefato executável. Evoluir para multi-module somente com fronteiras reais.
```
src/main/java/.../nexus/
  cli/             # picocli, parsing, saída e exit codes
  application/     # AnalyzeArtifact, InspectArtifact, ExportReport
  domain/          # Artifact, ClassInfo, MethodId, CallSite, Finding, Evidence, Diagnostic
  archive/         # JarInput, ClassInput, BoundedReader, LayoutResolver
  bytecode/        # ASM visitors, model mapping, instruction references
  analysis/        # endpoint, dependency, call references, indicators
  export/          # JSON, Markdown, GraphML
  infrastructure/  # file IO, hashing, clocks/limits, logging
src/test/java/...
src/test/resources/...
```
Direção de dependência: cli -> application -> domain/ports; adapters implementam portas quando substituição/teste justifica. Domain não conhece ASM, Jackson ou picocli. Application coordena etapas. Sem Spring, banco, serviços externos ou arquitetura distribuída.

## Pipeline
Validate/Hash -> Inventory -> Select Layout/Release -> Parse ClassFile -> Build Index -> Analyze -> Validate Evidence -> Export. Ordenar por archive path e identificador de classe/método. Isolar parsing por entrada e evitar compartilhar estado mutável. MVP sequencial com medição; paralelismo só se benchmark justificar.

## ADR-001 — ASM em vez de decompilação como fonte primária
ASM ClassReader/visitors dão acesso a metadados e instruções. Usar reader sem SKIP_CODE quando chamadas são necessárias, sem SKIP_DEBUG quando linhas são necessárias. Não usar COMPUTE_FRAMES nem carregar classes alvo. Opcional futuro: Vineflower/CFR para visualização; resultado decompilado não é prova de fonte original.

## ADR-002 — Java 21
Baseline LTS conservadora para CLI; testar compatibilidade com versões novas futuramente. O formato da classe alvo é independente do JDK que executa NEXUS; validar suporte do ASM e reportar formatos/versões não reconhecidos. Não fixar versão de dependência sem verificar repositório oficial.

## ADR-003 — modelagem do grafo
MethodId = identidade do artefato/entrada + nome interno de classe + nome de método + descriptor. Referência a método externo por owner/name/descriptor, com resolução explícita quando houver um candidato único no índice. A presença de uma aresta não demonstra execução. Usar biblioteca XML padrão ou equivalente segura para exportar GraphML. Não implementar Neo4j agora.

## ADR-004 — fronteira de confiança
Não executar código-alvo, nem usar subprocessos no caminho crítico. Archive contents e strings são hostis por padrão. Sem extração para disco quando viável; se necessária no futuro, staging dedicado, caminhos validados, quotas e limpeza. Relatórios escapam texto de entrada; dados sensíveis são minimizados. Se houver LLM no futuro, use apenas dados explicitamente aprovados e trate conteúdo analisado como dados, não como comandos.

## ADR-005 — dependências e build
ASM core (avaliar tree apenas quando necessário), picocli, Jackson, JUnit Jupiter; Maven Compiler, Surefire/Failsafe conforme necessidade, plugin de empacotamento e Enforcer. Registrar licenças e versões, evitar dependências duplicadas, gerar SBOM posteriormente. Usar fixtures próprias compiladas no build. CLI fat JAR com main class explícita; verificar empacotamento, não pressupor nome final.

## Extensões futuras
Adapter de decompilação opcional, análise de fluxo e resolução avançada (SootUp), API/MCP com operações somente leitura, integração com Ollama para síntese citável, Android e outros formatos. Cada extensão tem contrato, limites e testes separados. Não antecipar infraestrutura.
