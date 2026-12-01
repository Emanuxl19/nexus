# Estado da implementação — NEXUS v0.1

Atualizado em 26/11/2026. Este arquivo é o ponto de retomada: o que foi feito, o que foi executado e o que falta.

## Plano e situação

| Marco | Entrega | Situação |
|---|---|---|
| M0 | Ambiente, versões, licenças, Maven, CLI mínima, fixtures | Concluído |
| M1 | Validação/hash, leitor limitado, inventário ASM, JSON, fatia vertical | Concluído |
| M2 | Layout Boot e bibliotecas aninhadas, multi-release, dependências, chamadas e grafo | Concluído |
| M3 | Endpoints declarados, indicadores, diagnósticos, evidências, Markdown e GraphML | Concluído |
| M4 | Hardening de arquivos, revisão independente, smoke tests, documentação | Concluído (ver "Revisão independente") |

Riscos acompanhados: versões de dependências (conferidas no Maven Central), leitura de ZIP hostil (limites e
testes T05–T07), vazamento de literais (T18), promessas além do implementado (seção "Não implementado").

## Ambiente usado

- Windows 11 Pro 10.0.26100, PowerShell 5.1 e Git Bash.
- JDK do build e dos testes: Microsoft OpenJDK 21.0.10+7-LTS (`JAVA_HOME` apontado para ele; o JDK padrão da
  máquina é 17.0.16 e é recusado pelo Enforcer).
- Apache Maven 3.9.12. Git 2.52.0.
- Rede disponível apenas para o Maven Central.

## Versões e licenças resolvidas

Versões lidas de `maven-metadata.xml` em `repo1.maven.org` em 26/11/2026; licenças lidas dos POMs baixados.

| Artefato | Versão | Licença no POM | Escopo |
|---|---|---|---|
| org.ow2.asm:asm | 9.11.1 | BSD-3-Clause | runtime |
| info.picocli:picocli | 4.7.7 | Apache License 2.0 | runtime |
| com.fasterxml.jackson.core:jackson-databind | 2.23.0 | Apache License 2.0 | runtime |
| com.fasterxml.jackson.core:jackson-core | 2.23.0 | Apache License 2.0 | runtime (transitiva) |
| com.fasterxml.jackson.core:jackson-annotations | 2.23 | Apache License 2.0 | runtime (transitiva) |
| org.junit.jupiter:junit-jupiter | 6.1.3 | Eclipse Public License 2.0 | teste |
| org.springframework:spring-web, spring-tx | 7.0.11 | Apache License 2.0 | teste (anotações das fixtures) |

Plugins: compiler 3.16.0, surefire/failsafe 3.6.1, shade 3.6.2, jar 3.5.1, enforcer 3.7.0, resources 3.5.0,
clean 3.5.0, install 3.2.0, wrapper 3.3.4. Versões beta/milestone (plugins 4.0.0-beta, JUnit 6.2.0-M1) foram
descartadas. Apenas ASM core é usado; `asm-tree` não foi necessário.

## Execução registrada

Comandos reais desta sessão, a partir da raiz do repositório com `JAVA_HOME` no JDK 21.

| Comando | Resultado |
|---|---|
| `mvn -B -ntp clean verify` (execução final, após as correções da revisão) | `BUILD SUCCESS`, código 0. Surefire: 54 testes, 0 falhas, 0 ignorados. Failsafe: 4 testes, 0 falhas |
| `mvn wrapper:wrapper -Dmaven=3.9.12 -Dtype=only-script` | `mvnw` e `mvnw.cmd` gerados |
| `java -jar target\nexus-0.1.0.jar --help` | código 0 |
| `java -jar target\nexus-0.1.0.jar --version` | `nexus 0.1.0`, código 0 |
| `... analyze target\fixtures\demo-boot-app.jar --out docs\examples\demo-boot-app --include-libs` | código 0; 16 classes, 44 referências de chamada, 18 achados, 3 diagnósticos (17 e 4 antes da resolução de anotações compostas); três relatórios gravados |
| mesmo `analyze` repetido sem `--overwrite` | código 2, nenhum arquivo alterado |
| `... inspect target\fixtures\demo-boot-app.jar --endpoints` | código 0, 12 mapeamentos |
| `... inspect target\fixtures\demo-boot-app.jar --dependencies` | código 0, 6 dependências (2 OBSERVED, 2 INFERRED, 2 UNKNOWN) |
| `... graph target\fixtures\simple-shapes.jar --format graphml --out target\smoke\simple.graphml` | código 0 |
| `... report target\fixtures\simple-shapes.jar --format markdown --out target\smoke\simple.md` | código 0 |
| `... inspect target\fixtures\simple-shapes.jar --classes --max-entries 2` | código 3, diagnóstico `LIMIT_ENTRIES` |
| `... inspect pom.xml --classes` | código 4, formato não reconhecido |
| `... inspect target\fixtures\demo-boot-app.jar` (sem visão) | código 2 |
| `... inspect target\nexus-0.1.0.jar --classes` (o próprio JAR do NEXUS) | código 0; 1.458 classes |

Os smoke tests de `analyze`, limite (código 3), entrada inválida (código 4) e autoanálise foram repetidos no JAR
final, depois das correções da revisão, com os mesmos códigos.

Histórico: a primeira execução dos testes teve 2 falhas, ambas da fixture (o `javac` emite `toString()` com dono
`java.lang.Object`; a fixture passou a usar um método herdado de classe própria). O primeiro teste de integração
de `--help` falhou porque o picocli ativava cores ANSI sob Git Bash; a CLI agora emite sempre texto puro.

Não executado: o Maven Wrapper em si (`mvnw.cmd clean verify`), porque baixaria uma segunda distribuição do
Maven; build em Linux/macOS; JDK 25; benchmark de tempo e memória.

## Checklist de aceite

| ID | Caso | Teste | Situação |
|---|---|---|---|
| T01 | JAR simples, campos, interfaces, sobrecargas | `InventoryTest.t01` | Passa |
| T02 | `.class` isolado sem manifest fictício | `InventoryTest.t02` | Passa |
| T03 | Layout Spring Boot, libs listadas, flag controla análise | `LayoutTest.t03` | Passa |
| T04 | Multi-release base/11/21, alvos 8/17/21/25, sem flag usa base | `LayoutTest.t04_*` | Passa |
| T05 | Inválido, truncado, classe corrompida entre válidas | `RobustnessTest.t05_*` | Passa |
| T06 | `../`, absolutos, barra invertida, duplicatas | `RobustnessTest.t06_*` | Passa |
| T07 | Limites de entrada, bytes, entradas, profundidade, tempo, saída | `RobustnessTest.t07_*` | Passa |
| T08 | invokestatic/special/virtual/interface, lambda | `CallReferenceTest.t08_*` | Passa |
| T09 | Sem debug info, linha nula | `InventoryTest.t09` | Passa |
| T10 | `@GetMapping`, `@PostMapping`, `@RequestMapping`, arrays, aliases, ANY | `EndpointTest.t10` | Passa |
| T11 | Placeholder, anotação composta, alias conflitante, interface | `EndpointTest.t11` | Passa |
| T12 | Coordenadas observadas, inferidas e desconhecidas | `DependencyTest.t12` | Passa |
| T13 | Inicializador estático com efeito colateral não roda | `RobustnessTest.t13` | Passa |
| T14 | Unicode, caracteres XML e Markdown nos três formatos | `ExportTest.t14_*` | Passa |
| T15 | Duas análises, conteúdo idêntico, sem metadado volátil | `ExportTest.t15_*` | Passa |
| T16 | `--help`, `--version`, uso inválido, saída existente, symlink | `CliTest.t16_*`, `NexusJarIT` | Passa |
| T17 | Sem endpoints, classes externas não resolvidas | `EndpointTest.t17` | Passa |
| T18 | Strings com segredos e comandos não expostas nem executadas | `ExportTest.t18_*` | Passa |

Definition of Done:

1. `mvn clean verify` com código 0 — atendido (JDK 21.0.10, 54 + 4 testes).
2. JAR executado sobre fixture gerada, JSON/Markdown/GraphML verificados — atendido (tabela acima e `NexusJarIT`).
3. Achados rastreáveis, sem campo fabricado, parciais testados — atendido; `FindingFactory` recusa achado sem
   evidência com entrada.
4. README com build, CLI, exemplos e limitações — atendido.
5. Revisão independente de archive/IO — ver seção abaixo.
6. Itens não concluídos registrados — seção "Não implementado".

## Decisões tomadas na implementação

- **Leitura por `ZipInputStream`** nos dois níveis (arquivo e biblioteca aninhada): expõe entradas duplicadas e
  permite medir os bytes realmente descompactados. Como o fluxo não revela corte no diretório central nem entradas
  escondidas atrás de bytes inválidos, o registro de fim de diretório central é lido à parte: ele precisa terminar
  exatamente no fim do arquivo (`ARCHIVE_TRUNCATED`) e a contagem que declara precisa bater com as entradas lidas
  (`ARCHIVE_ENTRY_COUNT_MISMATCH`, `ARCHIVE_ENTRY_COUNT_UNVERIFIED`, `NESTED_ARCHIVE_INCONSISTENT`).
- **Parcial = existe diagnóstico de severidade ERROR.** ERROR significa que alguma entrada não foi inspecionada
  (classe corrompida, nome inseguro, duplicata, limite atingido, archive truncado). Limitações de análise, como
  anotação composta ou placeholder, são WARNING e não tornam o resultado parcial.
- **Limite de tamanho do arquivo de entrada rejeita (código 4); os demais limites interrompem e devolvem parcial
  (código 3)**, pois ainda há resultado utilizável.
- **`UNRESOLVED`** é usado quando o dono simbólico está no artefato mas o método não é declarado nele (herdado ou
  ausente) ou quando o dono é ambíguo. Donos externos mantêm a classificação do opcode com resolução `EXTERNAL`.
  Desde o schema 1.1, o método herdado de um supertipo presente no artefato deixa de ser `UNRESOLVED` e sai com
  resolução `DECLARED_ON_SUPERTYPE` (ver `docs/adr/0007-hierarquia-so-dentro-do-artefato.md`).
- **Sítio `invokedynamic`** vira um nó próprio no grafo; os method handles do bootstrap são registrados, mas não
  viram aresta para o método de implementação.
- **Sem metadado volátil**: os relatórios não têm data nem caminho absoluto, então não há o que separar.
- **`--format all`** inclui o GraphML além de JSON e Markdown.
- **Saída existente sem `--overwrite`** retorna 2 (uso inválido), verificada antes de analisar.
- **Mapeamento com `value` e `path` diferentes** não gera endpoint, apenas diagnóstico.
- **Valores de anotações não são exportados** no inventário (apenas o tipo), porque podem conter literais sensíveis.

## Não implementado na v0.1

- Resolução de hierarquia de tipos, despacho virtual, reflexão, DI e alvos de `invokedynamic`.
- Anotações de mapeamento compostas, herança de mapeamentos, `@HttpExchange`, rotas programáticas e resolução de
  placeholders: apenas diagnosticadas.
- Seleção multi-release dentro de bibliotecas aninhadas; aninhamento além de um nível.
- WAR, AAR, JMOD, `module-info.class`, JAR com script prefixado.
- Conferência completa do diretório central do ZIP contra os cabeçalhos locais (nomes e offsets); só a contagem de
  entradas é comparada, e archives ZIP64 ficam sem essa conferência.
- Detecção de SQL montado por concatenação (`makeConcatWithConstants`) ou em arquivos de recursos.
- Atributos de class file além dos listados no README (por exemplo `InnerClasses`, `NestHost`, componentes de
  record, anotações de parâmetro e de tipo).
- Status `VERIFIED`, SBOM, CI, benchmark, decompilação, MCP, LLM (roadmap v0.2+).
- Opções de linha de comando para os limites de saída (`maxFindings`, `maxCallEdges`, `maxDiagnostics`); existem
  na API e são testados, com padrões de 100.000, 2.000.000 e 1.000.

## Skills, agentes e fontes

- As Skills e os agentes locais do NEXUS (`.claude/skills/`, `.claude/agents/`) citados em `CLAUDE.md` **não foram
  fornecidos** junto com os documentos; os diretórios não existem neste repositório.
- `scripts/baixar-referencias.ps1` **não foi executado**: nenhum repositório de terceiros foi clonado ou ativado.
- Foram seguidas as práticas de TDD, verificação antes de concluir e revisão de código já disponíveis na sessão.
- Fontes consultadas durante a implementação: `maven-metadata.xml` e POMs no Maven Central (versões e licenças).
  As APIs de ASM, picocli, Jackson e as regras de JAR multi-release e de `@RequestMapping` foram aplicadas a partir
  de conhecimento prévio e validadas pelos testes, sem nova consulta às páginas listadas em
  `docs/05_REFERENCIAS_E_SKILLS.md`.

## Revisão independente

Um agente revisor separado, somente leitura, analisou `archive/`, `SafeFileWriter`, `ArtifactAnalyzer`,
`ClassFileParser`, os exportadores e `SqlText` contra R01, R02, os limites e a ADR-004. Ele não executou nada.

Defeitos confirmados e corrigidos, cada um com teste em `ReviewRegressionTest`:

| Defeito | Correção |
|---|---|
| Qualquer `PK\5\6` nos últimos 64 KiB era aceito como fim do archive, então um JAR truncado podia parecer completo | O registro precisa terminar exatamente no fim do arquivo |
| Entradas depois de um cabeçalho local inválido sumiam sem diagnóstico | A contagem declarada no diretório central é comparada com as entradas lidas, também nas bibliotecas aninhadas |
| Call sites eram acumulados sem teto antes do corte, permitindo esgotar a memória com classes muito compressíveis | `ParseBudget` limita call sites e strings retidas durante o parsing |
| Com manifest, `pom.properties` ou biblioteca duplicados, a primeira cópia continuava em uso | A contribuição da primeira cópia é retirada, inclusive as classes da biblioteca |
| `Multi-Release` era procurado com diferença de maiúsculas, ao contrário da especificação de JAR | Atributos do manifest comparados sem diferenciar maiúsculas |
| Literais numéricos e literais com aspas não fechadas escapavam da redação de SQL | Ambos são redigidos |

Pontos plausíveis também tratados: caracteres bidirecionais e de largura zero agora aparecem escapados, e o
Markdown não deixa `www.` nem `@` virarem link automático.

Pontos apontados e **não** alterados:

- O hash SHA-256 e a varredura leem o arquivo em momentos distintos; se o arquivo mudar entre as duas leituras, o
  hash não descreve os bytes analisados. Registrado nas limitações do relatório.
- Sem `--overwrite`, a gravação final verifica a existência e depois move o arquivo, o que deixa uma janela de
  corrida para outro processo local em sistemas POSIX. Não é alcançável a partir do conteúdo do archive.
- Se o limite de diagnósticos estourar, a mensagem específica de um limite pode ser descartada; o resultado continua
  marcado como parcial e `DIAGNOSTICS_TRUNCATED` é emitido.

Áreas consideradas corretas pelo revisor: nomes de entrada nunca usados como caminho, limites medidos nos bytes
lidos, exceções de ZIP/manifest/ASM convertidas em diagnóstico, profundidade de anotações limitada, ausência de
backtracking catastrófico nas expressões de SQL, escape do GraphML, recusa de symlink na escrita.

A revisão foi de leitura de código, feita por um modelo; não substitui auditoria de segurança nem fuzzing.

## Quality gate (26/11/2026, segunda etapa)

Aplicação da primeira etapa de `Java_Engineering_Harness_Claude_Quality_Gates.md`. Detalhes, limites e pendências em
`docs/QUALITY_GATE.md`.

| Comando | Resultado |
|---|---|
| `mvn -B -ntp clean verify` (baseline, POM original) | código 1: `DependencyTest.t12` falhou por data de entrada do ZIP vinda do relógio (teste intermitente) |
| `mvn -B -ntp clean verify spotless:check` (baseline com relatórios, sem gates bloqueantes) | código 0. 54 + 4 testes. Linhas 91,5%, branches 80,0%. SpotBugs: 68 achados `EI_EXPOSE_REP`/`EI_EXPOSE_REP2` |
| `mvn -B -ntp clean verify` (gates ligados, após as correções) | código 0. Surefire 65 testes, Failsafe 4. JaCoCo: linhas 91,68%, branches 80,08%. SpotBugs: 0 achados em 87 classes, FindSecBugs carregado. Spotless: 96 arquivos limpos |
| `scripts/quality-gate.ps1` (via `mvnw.cmd`) | código 0, mesmos números. Primeira execução real do Maven Wrapper |

Mudanças de código: 13 records passaram a copiar coleções e arrays (`ImmutabilityTest`); o manifest é `SortedMap`;
`JarBuilder` usa data fixa; `ArchitectureTest` com 8 regras ArchUnit.

Terceira etapa, mesmo dia: 16 testes novos de entrada malformada (`ArchiveUnitsTest`, `MalformedInputTest`).
`mvn -B -ntp clean verify` com código 0: Surefire 81, Failsafe 4, linhas 93,77%, branches 86,37% (`archive` 95,3%,
`bytecode` 84,7%), SpotBugs 0. Ratchet elevado para 93% e 86%. Corrigido o diagnóstico de versão de classe não
suportada, que nunca era emitido com o ASM 9.11.1. Oito Skills de terceiros instaladas (`docs/SKILLS_CATALOG.md`).

Quarta etapa, mesmo dia: `ClassFileParserTest` (9 testes) e fixture `fixtures.meta.Instructions`.
`mvn -B -ntp clean verify` com código 0: Surefire 90, Failsafe 4, linhas 94,74% (1946 de 2054), branches 87,11%
(831 de 954; `bytecode` 92,9%, `archive` 95,3%), SpotBugs 0. Ratchet elevado para 94% e 87%. Os 6 branches que
restam em `bytecode` são defesas que o ASM não aciona.

Quinta etapa, mesmo dia: revisão independente por agente só de leitura, veredito `APPROVED`. Dois achados `MEDIUM`
corrigidos, cada um com teste que falhava antes: conteúdo de entrada-diretório agora conta em `maxTotalBytes`, e a
contagem ZIP64 (`0xFFFF`) gera `ARCHIVE_ENTRY_COUNT_UNVERIFIED` em vez de desligar a conferência em silêncio.
`mvn -B -ntp clean verify` com código 0: Surefire 94, Failsafe 4, linhas 94,76% (1952 de 2060), branches 87,08%
(836 de 960), SpotBugs 0. Achados `LOW` abertos listados em `docs/QUALITY_GATE.md`.

Sexta etapa, 27/11/2026: `maxEntries` passou a valer por arquivo (cada biblioteca aninhada conta à parte), com dois
testes. `mvn -B -ntp clean verify` com código 0: Surefire 96, Failsafe 4, SpotBugs 0. Gitleaks 8.30.1 e OSV-Scanner
2.7.1 baixados dos releases oficiais com checksum conferido: sem segredos e sem vulnerabilidades conhecidas. Actions
do workflow fixadas por SHA. Primeiro push para o repositório privado no GitHub e primeira execução do CI
(Linux, JDK 21): sucesso.

Sétima etapa, 27/11/2026: PIT 1.30.2 no perfil `mutation`, só em `archive` e `bytecode`. Primeira medição 79%
(304 de 385); depois de 21 testes novos (`ByteAccountingTest` e quatro em `ClassFileParserTest`), 95% (366 de 385).
Limite do perfil em 94%. `mvn -B -ntp clean verify` com código 0: Surefire 108, Failsafe 4, linhas 94,96%, branches
87,42%, SpotBugs 0.

Oitava etapa, 27/11/2026: Jazzer 0.30.0 com dois alvos em `HostileInputFuzzTest`. A primeira rodada achou em 30
segundos um `AssertionError` do ASM que escapava do parser e derrubava a análise inteira; corrigido, com teste e
semente. Depois da correção: 440 mil execuções em `classBytes` e 837 em `archiveBytes`, sem achados.
`mvn -B -ntp clean verify` com código 0: Surefire 115, Failsafe 4, linhas 94,96%, branches 87,53%, SpotBugs 0.
Job `security-scan` no CI com Gitleaks e OSV-Scanner.

Nona etapa, 27/11/2026: achados `LOW` da revisão fechados. `ImmutabilityTest` cobre os 13 records; a cópia de
`Map<String,Object>` em `AnnotationInfo` e `Finding` passou a incluir listas e mapas aninhados (`Snapshots`).
Teste novo para biblioteca aninhada que quebra no meio da leitura. `mvn -B -ntp clean verify` com código 0:
Surefire 118, Failsafe 4, linhas 95,13% (1975 de 2076), branches 87,60% (848 de 968), SpotBugs 0. Ratchet de
linhas em 95%.

Décima etapa, 27/11/2026: alvo de fuzzing `archiveStream` (scanner lido da memória) e rodada longa sem achados:
3,37 milhões de execuções em `archiveStream` e 12,7 milhões em `classBytes` (10 minutos cada), 6,4 mil em
`archiveBytes` (5 minutos). `mvn -B -ntp clean verify` com código 0: Surefire 122, Failsafe 4, SpotBugs 0.

Décima primeira etapa, 27/11/2026: `SECURITY.md`, `docs/TESTING_STRATEGY.md` e seis registros de decisão em
`docs/adr/`. Só documentação; nenhum código alterado.

Décima segunda etapa, 27/11/2026: PIT estendido a `dev.nexus.analysis`. Primeira medição 76% (165 de 217); depois
de 15 testes em `AnalysisUnitsTest`, 94% (205 de 217). Os três pacotes juntos: 96% (575 de 602), limite do perfil
em 95%. `mvn -B -ntp clean verify` com código 0: Surefire 137, Failsafe 4, linhas 96,92% (2012 de 2076), branches
91,84% (889 de 968), SpotBugs 0. Ratchet em 96% e 91%.

Décima terceira etapa, 27/11/2026: CI em matriz com JDK 21 e JDK 25 (Temurin 25.0.5). Os dois passam com 137 + 4
testes. No JDK 25, Jazzer e Spotless emitem avisos de API em remoção (`sun.misc.Unsafe`, acesso nativo).

Décima quarta etapa, 27/11/2026: CI também em Windows (verde, nenhum teste pulado). PIT estendido ao projeto
inteiro: os pacotes que faltavam mediram 60% (295 de 489); com `GoldenReportTest`, `LimitsAndCliUnitsTest` e
`DeadlineTest`, o projeto inteiro chegou a 94% (1027 de 1091), limite em 93%. `Deadline` aceita um relógio externo
para teste e não estoura mais com orçamento muito grande. `mvn -B -ntp clean verify` com código 0: Surefire 152,
Failsafe 4, linhas 97,26% (2022 de 2079), branches 93,40% (906 de 970), SpotBugs 0. Ratchet em 97% e 93%.

Décima quinta etapa, 27/11/2026: workflow `Deep Checks` (PIT e fuzzing semanais, com disparo manual) e remoção
do corte morto de referências de chamada em `ArtifactAnalyzer.assemble`. `mvn -B -ntp clean verify` com código 0:
Surefire 152, Failsafe 4, linhas 97,40% (2022 de 2076), branches 93,49% (905 de 968), SpotBugs 0. Primeira execução
do workflow no GitHub com sucesso: PIT 1023 de 1088 (94%) em 8 min 13 s; fuzzing de 5 minutos por alvo com 24,8
milhões (`classBytes`), 7,7 milhões (`archiveStream`) e 760 mil (`archiveBytes`) execuções, sem achados.

Décima sexta etapa, 27/11/2026 (início da v0.2): chamadas a métodos herdados são resolvidas pela hierarquia de
tipos do artefato (`TypeHierarchy`). Resoluções novas `DECLARED_ON_SUPERTYPE` e `AMBIGUOUS_SUPERTYPE`, campo
`target.declaringClass` no JSON, diagnóstico `HIERARCHY_SEARCH_LIMITED`, `schemaVersion` 1.1. Relatórios de exemplo
e arquivos de referência regerados. `mvn -B -ntp clean verify` com código 0: Surefire 166, Failsafe 4, linhas 97,54%
(2143 de 2197), branches 93,81% (985 de 1050), SpotBugs 0. PIT em `dev.nexus.analysis`: 261 de 274 (95%); em
`TypeHierarchy` sobrou um mutante de fronteira equivalente.

Décima sétima etapa, 27/11/2026: anotações de mapeamento compostas. Uma anotação do artefato que carrega um único
mapeamento e não tem atributo com `@AliasFor` passa a gerar endpoint, com status `INFERRED` e o campo
`viaAnnotations`; os demais casos continuam só com `COMPOSED_MAPPING_UNSUPPORTED` e sem endpoint. Atalho
`nexus.cmd` na raiz. `mvn -B -ntp clean verify` com código 0: Surefire 169, Failsafe 4, linhas 97,48% (2170 de
2226), branches 93,74% (1003 de 1070), SpotBugs 0. PIT em `EndpointAnalyzer`: 101 de 102.

Décima oitava etapa, 27/11/2026: `@AliasFor` em anotações compostas. O parser passou a ler `AnnotationDefault`
(`MethodInfo.annotationDefault`, não exportado). Atributos com `@AliasFor` explícito para o mapeamento carregado
sobrescrevem `value`, `path`, `params`, `headers`, `consumes`, `produces` e, em `@RequestMapping`, `method`.
Correção da etapa anterior: atributo com nome de atributo de mapeamento e sem `@AliasFor` deixa de ser ignorado e
gera diagnóstico, porque a sobrescrita por convenção depende da versão do Spring. `mvn -B -ntp clean verify` com
código 0: Surefire 181, Failsafe 4, linhas 97,54% (2219 de 2275), branches 93,95% (1041 de 1108), SpotBugs 0. PIT em `EndpointAnalyzer`,
`bytecode`, `MethodInfo` e `Snapshots`: 293 de 295.

Décima nona etapa, 27/11/2026: validação em artefatos reais. Autoanálise do JAR do NEXUS (1.466 classes, 55.259
referências, 2,6 s, código 0): 3.342 chamadas saíram como `DECLARED_ON_SUPERTYPE` e 405 continuaram `UNRESOLVED`;
na v0.1 as 3.747 eram `UNRESOLVED`. Todas as 405 têm supertipo fora do artefato. Uma conferência independente,
refeita a partir do inventário de classes do relatório, confirmou as 3.342 e virou o teste de integração
`NexusJarIT.inheritedTargetsOfTheSelfAnalysisAgreeWithTheReportedHierarchy`. Num projeto Spring Boot real (10
classes já compiladas, empacotadas num JAR temporário), os 4 endpoints reportados conferem com o código-fonte.
`mvn -B -ntp clean verify` com código 0: Surefire 181, Failsafe 5, SpotBugs 0. Limite desta validação: nenhum dos
dois artefatos usa anotação composta própria, então a resolução de `@AliasFor` só foi exercitada pelas fixtures.

Vigésima etapa, 27/11/2026: comando `diff` (comparação entre duas versões de um artefato). `ArtifactComparator`
compara dois resultados de análise: classes por nome, membros por nome e descriptor, endpoints por caminho, método
HTTP e handler, dependências por papel e coordenadas. Relatório em Markdown ou JSON (`DiffExporter`), com esquema
próprio 1.0. Caso real: cópia do `desafioapi` com três alterações no controlador; o relatório mostrou as três e
nada mais. `mvn -B -ntp clean verify` com código 0: Surefire 192, Failsafe 5, linhas 97,78% (2559 de 2617), branches 94,47% (1179 de 1248),
SpotBugs 0. PIT nas classes novas: 112 de 121 na primeira rodada, 116 de 117 depois de quatro testes novos e da
remoção de duas ordenações redundantes; o que sobrou é equivalente.

Vigésima primeira etapa, 27/11/2026: comando `decompile`, com Vineflower 1.12.0 (Apache 2.0, artefato `slim`)
isolado em `dev.nexus.decompile`. Escolha feita pelo mantenedor entre três opções, depois de avaliação de licença,
manutenção e chamadas sensíveis (ADR 0011). `ClassFileCollector` reúne os bytes pelo leitor da análise;
`DecompileService` aplica prazo por classe e transforma falhas em diagnóstico. Durante a etapa: a catraca de
cobertura barrou o build em 96,93% e foi atendida com testes; o SpotBugs apontou ReDoS na validação do nome, trocada
por um laço; o PIT revelou que uma classe de nome iniciado por `$` não era encontrada, corrigido. `mvn -B -ntp clean
verify` com código 0: Surefire 211, Failsafe 5, linhas 97,33% (2773 de 2849), branches 94,15% (1271 de 1350), SpotBugs 0. PIT nas classes
novas: 92 de 97. Gitleaks e OSV-Scanner sem achados com a dependência nova. JAR com 4,3 MB; autoanálise com 1.919
classes em cerca de 5 s. No `desafioapi`, `TransacaoController` decompilado em 118 linhas com os mapeamentos.
Workflow `Deep Checks` disparado depois do push: PIT no projeto inteiro com 1330 de 1402 (95%) e fuzzing de 3
minutos por alvo sem achados.

Vigésima segunda etapa, 28/11/2026: versão 0.2.0. `pom.xml`, README e `SECURITY.md` atualizados; `CHANGELOG.md`
criado; `nexus.cmd` passou a localizar o JAR sem depender do número da versão; o teste de integração compara a
versão impressa com a do build em vez de um texto fixo. Os quatro arquivos de referência mudaram em uma linha cada
(a da versão), conferido no diff. `mvn -B -ntp clean verify` com código 0: Surefire 211, Failsafe 5, SpotBugs 0;
`nexus.cmd --version` imprime `nexus 0.2.0`. Ainda sem tag, sem release publicado e sem licença: dependem de
decisão do mantenedor. As linhas acima que citam `nexus-0.1.0.jar` registram o que foi executado na época.

Não executado nesta etapa: Gitleaks, análise de dependências vulneráveis, PIT, Jazzer, CI, build em Linux e a revisão
independente das mudanças.

## Próximos passos sugeridos

1. Rodar o build em Linux para validar a portabilidade (o wrapper já rodou no Windows em 26/11/2026).
2. CI em macOS (hoje roda em Linux e Windows).
3. Decidir se o repositório recebe o primeiro commit e uma licença própria.
4. A v0.2 está completa: hierarquia de tipos, anotações compostas com `@AliasFor` explícito, comparação entre versões e decompilação opcional. Falta decidir a versão (0.2.0) e a licença do projeto antes de publicar.

Vigésima terceira etapa, 28/11/2026: detecção de SQL Injection por fluxo de dados dentro do método (ADR 0012). `SqlFlowScanner` (asm-tree + asm-analysis) segue parâmetros e APIs de entrada até o argumento SQL de `Statement`, `Connection`, `JdbcTemplate`, `EntityManager` e `Session`; novo achado `SQL_INJECTION_CANDIDATE`, status `INFERRED`, e diagnóstico `SQL_FLOW_SKIPPED`. Durante a etapa: a primeira rodada do gate foi barrada pela catraca (linhas 96%, branches 91%); os testes novos revelaram que `char` nunca era seguido (o bytecode usa `ILOAD`/`ISTORE`), corrigido. Falso negativo conhecido e coberto por teste: elemento de `String[]` (`AALOAD`). `mvn -B -ntp clean verify` com código 0: Surefire 1142, Failsafe 5, linhas 97,4% (3046 de 3127), branches 93,5% (1448 de 1548), SpotBugs 0. Não executado: PIT, fuzzing dirigido ao scanner, Gitleaks/OSV, revisão independente e qualquer medição de precisão e revocação (só há 17 testes de fixture).

Vigésima quarta etapa, 28/11/2026: medição no OWASP Benchmark e fluxo por métodos auxiliares (ADR 0013, `docs/AVALIACAO_SQLI.md`). O conjunto `sqli` (504 casos, commit 10dfcc54) deu, para a análise de um método só, acerto de 3,3% e falsos positivos de 1,3%. Depois de `URLDecoder`/`Cookie`, resumos de retorno entre métodos e leituras de contêiner/array: acerto de 40,8% (111 de 272) e falsos positivos de 26,7% (62 de 232), pontuação 0,141. A segunda passada (`SqlFlowPass`) retém bytes de classes com sumidouro, até 256 MiB. Novo `scripts/owasp_benchmark_eval.py`. Falsos positivos restantes: condições constantes e elementos de lista, que o analisador não avalia. Os números do gate desta etapa ficam registrados na entrada seguinte, depois de rodado.

Gate da vigésima quarta etapa: `mvn -B -ntp clean verify` com código 0: Surefire 1145, Failsafe 5, linhas 97,31% (3147 de 3234), branches 93,24% (1503 de 1612), SpotBugs 0. Não executado: PIT, fuzzing dirigido à segunda passada, Gitleaks/OSV e revisão independente.

Vigésima quinta etapa, 28/11/2026: poda de ramos por constantes inteiras (ADR 0014) e fontes `getParameterMap`/`getParameterValues` no tipo `HttpServletRequest`. OWASP Benchmark `sqli`: de acerto 40,8% e falsos positivos 26,7% para acerto 53,3% (145 de 272) e falsos positivos 10,8% (25 de 232), pontuação 0,425. Dois defeitos achados pelos testes e pelo Benchmark: a mesclagem de constantes em laço (o `equals` do ASM iguala `INT_VALUE` a qualquer constante) e a lista de fontes por tipo estático da requisição. Risco registrado: os ajustes foram motivados pelos erros deste mesmo conjunto, então os números tendem a ser otimistas. Gate da etapa na entrada seguinte.

Gate da vigésima quinta etapa: `mvn -B -ntp clean verify` com código 0: Surefire 1152, Failsafe 5, linhas 97,51% (3252 de 3335), branches 93,48% (1606 de 1718), SpotBugs 0. A primeira versão da poda foi reprovada pelo SpotBugs (retorno `null` em `Boolean`, `equals` assimétrico em subclasses de `BasicValue`) e reescrita com um registro próprio e um enum de três estados; a medição no Benchmark não mudou. Não executado: PIT, fuzzing dirigido à segunda passada e à poda, Gitleaks/OSV e revisão independente.

Vigésima sexta etapa, 28/11/2026: segunda medição, independente, no Juliet Java v1.3 CWE-89 (2.220 famílias, 3.738 classes, `scripts/juliet_eval.py`): acerto 46,8%, falso positivo 19,5%, pontuação 0,274, contra 0,425 no Benchmark usado para ajustar. Causas medidas: fontes não reconhecidas (ambiente, propriedades, banco) e acusação de método auxiliar sem olhar os chamadores. Nenhum código mudou nesta etapa (só o script e a documentação), por isso não houve novo gate.

Vigésima sétima etapa, 28/11/2026: resumos de sumidouro e fontes `ENVIRONMENT`/`DATABASE` (ADR 0015). O achado passa a aparecer na chamada que leva um valor externo a um método auxiliar que chega ao SQL (`viaHelper`), e deixa de aparecer no auxiliar que o próprio artefato chama. Juliet Java CWE-89 (independente): de acerto 46,8% e falsos positivos 19,5% para acerto 57,7% e falsos positivos 0,0% (pontuação 0,274 → 0,577). OWASP Benchmark inalterado: acerto 53,3%, falsos positivos 10,8%. `mvn -B -ntp clean verify` com código 0: Surefire 1156, Failsafe 5, linhas 97,44% (3354 de 3442), branches 93,13% (1667 de 1790), SpotBugs 0. Risco registrado: método chamado só por reflexão, lambda, injeção ou sobrescrita é tratado como chamado se houver qualquer chamada simbólica a ele. Não executado: PIT, fuzzing da segunda passada, Gitleaks/OSV e revisão independente.

Vigésima oitava etapa, 28/11/2026: revisão independente e incidente de CI. O CI do commit 1036d47 reprovou na cobertura de branches (92% contra 93%) porque o gate local contava com um corpus de fuzz que só existe aqui (`.cifuzz-corpus`, 914 arquivos, ignorado pelo git; o CI usa 7 sementes). Correções do revisor (ver o fim do ADR 0015): marcador de parâmetro, limite de frames, orçamento de passos, teto de chamadas por classe, propagação sem teto, deduplicação, recursão, sinalização do fallback. Medição inalterada: Benchmark 53,3%/10,8%; Juliet 57,7%/0,0%. Gate sem o corpus local, como o CI: Surefire 251, Failsafe 5, linhas 97,59% (3399 de 3483), branches 93,50% (1696 de 1814), SpotBugs 0. Passa a ser a forma de conferir antes de qualquer push. Não executado: PIT e fuzzing dirigido.

Vigésima nona etapa, 28/11/2026: `Deep Checks` (PIT + fuzzing) disparado sobre o commit 151889c, com resultado success (execução 46184022322). PIT no projeto inteiro: 1820 mutantes, 1686 mortos (92,64%, exibido como 93%), contra o limite de 93%; antes das etapas 23 a 28 eram 1330 de 1402 (95%). Classes novas: `SqlFlowScanner` 41 sobreviventes de 262 mutantes (84% mortos), `ConstantPruner` 10 de 99 (90%), `SqlFlowPass` 3 de 28. Os sobreviventes são em sua maioria mudanças de limite (`>` por `>=`) nos tetos e em contas de índice, e chamadas `void` sem efeito observável nos testes. A margem de mutação do projeto ficou mínima: qualquer classe nova com cobertura de mutação abaixo de 93% pode reprovar o `Deep Checks`. Fuzzing: `archiveStream`, `classBytes` e `archiveBytes` sem achados. Pendente: matar ou justificar os sobreviventes do `SqlFlowScanner` e do `ConstantPruner`.

Trigésima etapa, 28/11/2026: sobreviventes do PIT nas classes novas. Antes (execução 46184022322): `SqlFlowScanner` 41 de 262, `ConstantPruner` 10 de 99, `SqlFlowPass` 3 de 28 (54 no total). Depois de 31 testes novos (limites exatos de instruções, frames, chamadas por classe e profundidade; conteúdo, número e tamanho dos fragmentos; linha de origem; `concat` contra `trim`; índice do argumento SQL; `this`; receita vazia de `makeConcat`; retenção de classe sem chamada rastreável; resumo com poda; constantes `ICONST_M1`/`ICONST_5`, `IREM`, `GETSTATIC` e soma com valor desconhecido; laço com constante; teto global de chamadas), o PIT local nas três classes deu 396 mutantes e 379 mortos (96%). Restam 16, todos julgados equivalentes ou sem efeito observável: `tick()` removido de `follow`, `elements`, `collectOrigins` e `builder` (o orçamento continua sendo acionado pelos outros pontos); `addMarker` do `this` (um produtor ausente vira conjunto vazio, e `this` nunca é fonte); `isMutator` sempre verdadeiro (a taint do construtor só vem de mutadores, que já marcam concatenação); `lineOf` com `i > 0` (o primeiro nó nunca é número de linha); `depth - 1` no ramo `ALOAD` de `collectOrigins` (sem recursão possível por esse ramo); fragmento com exatamente 240 caracteres (cortar ou não dá o mesmo texto); `ternaryOperation`, `returnOperation` e `getSize` do `ConstantPruner` (o `BasicInterpreter` devolve sempre `null` para armazenamentos, só rejeita bytecode inválido, e o tamanho de `long` não muda o resultado); o limite do laço de substituição e a contagem de `POP` do `IF_ICMPEQ` (desequilibram uma pilha cujos valores não chegam a um sumidouro); o limite exato do teto global de 200.000 chamadas. Gate no modo CI (sem o corpus local): Surefire 270, Failsafe 5, linhas 97,67% (3402 de 3483), branches 93,83% (1702 de 1814), SpotBugs 0.

Trigésima primeira etapa, 28/11/2026: confirmação no GitHub do commit ecac0e3. `Java Quality Gate` com success nos quatro ambientes (Linux JDK 21 e 25, Windows JDK 21 e o scan de segurança). `Deep Checks` (execução 46212334833) com success: PIT no projeto inteiro com 1820 mutantes e 1731 mortos (95,1%), contra 92,64% antes dos testes novos; `SqlFlowScanner` com 9 sobreviventes de 262, `ConstantPruner` com 4 de 99 e `SqlFlowPass` com 0 de 35; fuzzing de `archiveStream`, `classBytes` e `archiveBytes` sem achados. Os 13 sobreviventes das três classes são os já justificados na etapa anterior.

Trigésima segunda etapa, 29/11/2026: fluxo por campos da própria classe (ADR 0016). Fontes externas escritas em campos `String` da classe chegam às leituras desses campos em outros métodos (`via field <nome>`), com repetição até estabilizar (4 rodadas). Juliet CWE-89: acerto 57,7% → 59,6% (1.280 → 1.324 de 2.220), falsos positivos 0,0%; Benchmark inalterado (53,3% / 10,8%). Gate sem o corpus local: Surefire 274, Failsafe 5, linhas 97,58% (3461 de 3547), branches 93,57% (1761 de 1882), SpotBugs 0, Spotless limpo. Revisão independente (só leitura): sem defeito em ordinais, ponto fixo e supressão; dois achados confirmados e corrigidos com teste (método ignorado contado em dobro em `SQL_FLOW_SKIPPED`; ponto fixo não exercitado, agora `FieldChain`, com sinalização quando as 4 rodadas acabam sem estabilizar). PIT na `SqlFlowScanner`: 311 mutantes, 295 mortos (94,9%); no primeiro PIT eram 19 sobreviventes, e `FieldReads`, `runsF4` e a verificação de zero ignorados mataram 5. Restam 16: os 13 já justificados e 3 novos equivalentes (`size() > 0` em dois pontos, porque método sem instruções não tem escrita nem sumidouro, e `writesTextField` sempre verdadeiro, que só acrescenta análises sem efeito), mais o `catch` defensivo em volta da poda, que não tem como ser provocado por bytecode válido. Não executado: fuzzing e `Deep Checks` desta etapa (dependem do push). Limites: sem parâmetro como fonte de campo, sem ordem de execução, sem herança.

Trigésima terceira etapa, 29/11/2026: CI do `e6acea0` (Quality Gate success nos quatro ambientes; `Deep Checks` success, PIT do projeto inteiro 1869 mutantes e 1779 mortos, 95,2%). Terceira medição, com código real do WebGoat-Lessons e rótulos feitos por agente que só leu o fonte (ver `docs/AVALIACAO_SQLI.md`): acerto 0 de 17 só nas lições e 6 de 17 (35,3%) com o container junto; falso positivo 1 de 74. Achados: o invólucro de entrada do projeto exige resumos de retorno de vários níveis (`getRawParameter(nome, padrão)` chama a versão de um argumento), e a coleta de campos do ADR 0016 ignora os resumos de retorno (defeito). Nenhum código mudou nesta etapa; só `scripts/webgoat_eval.py` e a documentação.

Trigésima quarta etapa, 29/11/2026: resumos de retorno em vários níveis e coleta de campos com resumos (ADR 0017). `SqlFlowPass.deepen` recalcula os resumos em até 3 rodadas, só dos métodos que chamam algo aprendido na rodada anterior, mais uma rodada de conferência que não é aplicada; sinaliza 1 `SQL_FLOW_SKIPPED` se ainda aprenderia, e conta o método que deixa de ser analisável. Testes novos: `ReturnChain`, `ParamChain` (ordem de argumentos trocada, sem aviso quando a cadeia termina no limite), `GrowingSummary` (resumo existente que ganha a entrada e mantém parâmetros; ramo decidido por constantes), método fundo demais. Os testes novos falham sem a função (rodadas zeradas; resumos fora da coleta de campos). Revisão independente (só leitura): quatro achados confirmados e corrigidos (aviso falso no limite exato, método incompleto sem sinal, custo sem filtro, testes só da marca de entrada); registrada sem correção a lacuna de retenção de auxiliares sem argumentos. Medição: WebGoat com container 6 → 11 de 17 (35,3% → 64,7%), falso positivo 1 de 74; Benchmark 0,425 e Juliet 0,596 inalterados. Gate sem o corpus local: Surefire 282, Failsafe 5, linhas 97,48% (3523 de 3614), branches 93,31% (1799 de 1928), SpotBugs 0, Spotless limpo. PIT: ver a linha seguinte. Não executado: fuzzing e `Deep Checks` desta etapa (dependem do push).

PIT da etapa 34 (`SqlFlowScanner` e `SqlFlowPass`, local): 376 mutantes, 355 mortos (94,4%); o primeiro PIT desta etapa deu o mesmo total, e os testes de `GrowingSummary` mataram os mutantes da poda e do resumo existente que cresce. Restam 21, todos julgados: 16 já justificados nas etapas anteriores (tetos de passos e de chamadas por classe, `tick()` removido, marcador do `this`, `isMutator`, fragmento de 240 caracteres, `size() > 0` na primeira passada, teto global de chamadas); 3 sem cobertura por serem `catch` defensivos que bytecode válido não aciona (poda e `Attempt` com exceção do analisador); e novos equivalentes: `size() > 0` na seleção de métodos (método sem instruções não tem escrita nem sumidouro), `callsAny` sempre verdadeiro (só reanalisa métodos a mais, o resultado é o mesmo), o OU de `merge` (o resumo novo contém o antigo, pois os resumos só crescem) e a contagem de método perdido, que os testes não distinguem porque a varredura conta o mesmo método. Não executado: fuzzing e `Deep Checks` (dependem do push).

Trigésima quinta etapa, 29/11/2026: CI do `6a7d09b` com success (Quality Gate nos quatro ambientes; `Deep Checks` com PIT de 1900 mutantes e 1803 mortos, 94,9%). Causas dos seis casos vulneráveis do WebGoat conferidas lendo o código: `String.split` não seguido (três casos), nome de arquivo enviado fora da lista de entradas (dois) e decodificação base64 por `new String(byte[])` (um, sem correção). ADR 0018: `split` como leitura de contêiner e fontes `FileItem`, `FileItemStream`, `MultipartFile` e `Part`. Testes novos (`SqlFlowInputApiTest`, `SplitValues`; falham sem o `split`). Medição: Juliet 59,6% → 74,5% (falso positivo 0,0%), WebGoat 11 → 16 de 17, Benchmark inalterado (0,425). Gate sem o corpus local: Surefire 286, Failsafe 5, linhas 97,49% (3530 de 3621), branches 93,31% (1799 de 1928), SpotBugs 0. Não executado: PIT, revisão independente, fuzzing e `Deep Checks` desta etapa (mudança só de dados, sem lógica nova).

Trigésima sexta etapa, 29/11/2026: quarta medição, em conjunto nunca visto (OWASP Security Shepherd, ver `docs/AVALIACAO_SQLI.md`), sem ajuste posterior: acerto 13 de 14 (92,9%), falso positivo 0 de 143, 3 `UNCLEAR` excluídos. O caso perdido repete o `new String(byte[])` depois de base64 que já faltava no WebGoat (`ChallengeScreen`). Rótulos por agente que só leu o fonte, com limites declarados (tabela por script, `SAFE` em geral constantes, método por regex). Nenhum código mudou nesta etapa. CI do `fea12ec`: Quality Gate success; `Deep Checks` em andamento ao escrever esta linha.

Trigésima sétima etapa, 29/11/2026: quinta medição (WebGoat atual, Spring) e correções dos padrões que os conjuntos reais mostraram (ADR 0019; ADR 0018 já enviado). Primeira leitura, antes de corrigir: Security Shepherd 13 de 14 (0 de 143 falsos positivos) e WebGoat atual 13 de 14 (0 de 14); o script de pontuação tinha três erros meus (crédito por auxiliar, cadeia de auxiliares, classe anônima), corrigidos depois de ver o resultado e declarados. Correções: `new String(byte[])`, decodificadores base64, `String.getBytes/toCharArray`, `get(Object)Object` em qualquer dono. Resultado: Shepherd 14 de 14, WebGoat atual 14 de 14, WebGoat 2016 17 de 17, falsos positivos 0/143, 0/14 e 1/74; Benchmark 0,425 e Juliet 0,745 inalterados; os três conjuntos reais passam a ser de ajuste. Revisão independente: dois achados confirmados e corrigidos (`get` estático lia um valor errado da pilha; `new String` varria todas as instruções a cada visita). Gate sem o corpus local: Surefire 291, Failsafe 5, linhas 97,48% (3563 de 3655), branches 93,17% (1828 de 1962), SpotBugs 0, Spotless limpo. PIT na `SqlFlowScanner`: 360 mutantes, 338 mortos (94,2%); restam 22: os já justificados nas etapas anteriores e dois novos sem efeito observável (`tick()` removido na indexação dos construtores de `String`, e `base + i` na resolução dos argumentos dos decodificadores, que têm um argumento). Não executado: fuzzing e `Deep Checks` desta etapa (dependem do push).

Trigésima oitava etapa, 29/11/2026: CI do `ee82074` com success (Quality Gate nos quatro ambientes; `Deep Checks` com os três fuzzers sem achado e PIT de 1928 mutantes e 1832 mortos, 95,0%). Regras de fluxo configuráveis (ADR 0020): `FlowRules` (domínio), `FlowRulesReader` (infraestrutura), `--flow-rules <arquivo>` nos comandos de análise, `SqlFlowScanner` com tabelas por instância (`MethodScan` passou a classe interna) e diagnóstico `FLOW_RULES_APPLIED` com o SHA-256 do arquivo. Critérios A01 a A07: A01 sem arquivo, Benchmark 0,425, Juliet 0,745 e os três conjuntos reais idênticos; A07, as lições do WebGoat 2016 sozinhas passaram de 0 de 17 para 17 de 17 com 1 regra de entrada (número de ajuste). Revisão independente (só leitura): três achados importantes corrigidos com teste (limite de tamanho burlável por pipe ou dispositivo; conteúdo depois do JSON aceito; mensagem de `kind` repetia o valor do arquivo) e outros de menor confiança (BOM, leitura dupla no `diff`, diagnóstico emitido primeiro, `kind` nulo); testes reforçados para A02 e A03 e com controles positivos. O SpotBugs apontou risco de ReDoS na validação do nome da classe e exposição de coleção interna; corrigidos. Gate sem o corpus local: Surefire 323, Failsafe 5, linhas 97,42%, branches 93,19%, SpotBugs 0, Spotless limpo. PIT (`FlowRules`, `FlowRulesReader` e `SqlFlowScanner`): 447 mutantes, 423 mortos (94,6%); restam 24: 22 já julgados nas etapas anteriores (quase todos em `SqlFlowScanner`), o retorno de lista vazia para campo ausente (equivalente) e `+` por `-` na soma de regras, para o qual escrevi depois um teste (`theThreeListsAreAddedTogetherAgainstTheMaximum`) sem repetir o PIT. Não executado: fuzzing e `Deep Checks` desta etapa (dependem do push).

Trigésima nona etapa, 29/11/2026: CI do `7525547` com success (Quality Gate nos quatro ambientes; `Deep Checks` com PIT de 2022 mutantes e 1923 mortos, 95,1%, e os fuzzers sem achado). Regras de fluxo (ADR 0020) já enviadas.

Quadragésima etapa, 29/11/2026: segredos fixos e criptografia fraca (ADR 0021, primeiro corte). `SecurityScanner` (bytecode) lê constantes por literal, `getBytes`/`toCharArray`, locais e cópias, em qualquer caminho, com orçamento de 100.000 passos por método, guarda de quadros e teto de 1.000 observações por classe; `SecurityObservationAnalyzer` gera os quatro achados `INFERRED`; o valor do segredo nunca sai (só `constantLength`). Medição em `docs/AVALIACAO_CRIPTO.md`: Benchmark `crypto` 130/130, `weakrand` 218/218, `securecookie` 36/36, `hash` 89/129, falso positivo 0; Juliet 191/284 (67,3%) com 34/284 de falso positivo (todos `AES` sem modo). Ajustes depois da primeira leitura, declarados: `PasswordAuthentication` e `KerberosKey` como destinos; constante por algum caminho. SQL inalterado (Benchmark 0,425; Juliet 0,745). Revisão independente (só leitura): quatro defeitos confirmados e corrigidos com teste (explosão exponencial na resolução, quadros enormes, `RSA/ECB`, texto e contagem sem teto) e métodos pulados passam a ser contados em `SQL_FLOW_SKIPPED`. Gate sem o corpus local: Surefire 359, Failsafe 5, linhas 97,50%, branches 93,08% (margem de 0,08 ponto), SpotBugs 0. PIT nas classes novas: 96 mutantes, 86 mortos (89,6%); os 10 sobreviventes são limites exatos (`>` por `>=` nos tetos de passos, profundidade, instruções e quadros), a soma do teto de observações, o `>= 0` de `constantLength` (0 nunca ocorre) e o retorno de conjunto vazio no corte de profundidade. Não executado: medição em código real (A05), fuzzing e `Deep Checks` desta etapa (dependem do push).

Quadragésima primeira etapa, 29/11/2026: CI do `5958950`: os três quality-gate com success e o scan de segurança reprovado pelo Gitleaks (`generic-api-key` na senha falsa de `fixtures/security/WeakSpots.java`, que existe para ser acusada). Corrigido com uma exceção restrita ao arquivo e ao valor em `.gitleaks.toml`, como as duas anteriores; o Gitleaks local passou a dar `no leaks found`. Medição em código real do ADR 0021 (A05): Security Shepherd e WebGoat atual compilados por inteiro, 65 linhas rotuladas às cegas por agentes que só leram o fonte. Acerto 9 de 25 (36%), falso positivo 4 de 38 (10,5%), 3 `UNCLEAR`. `WEAK_RANDOM` achou os 6 usos de segurança do WebGoat com 4 falsos positivos; segredo fixo 0 de 9 (destinos como `signWith` e comparação com constante não cobertos); criptografia e cookie perdem o uso errado de algoritmo forte e o cookie sem `setSecure`, fora do corte. Correção do pontuador depois de ver o resultado, declarada. Nenhum código de produção mudou. Não executado: `Deep Checks` desta etapa.

Quadragésima segunda etapa, 29/11/2026: CI do `a76586d` com success: `Java Quality Gate` nos quatro jobs (incluindo o scan de segurança, agora sem o achado do Gitleaks) e `Deep Checks` (execução 46318414116) com PIT do projeto inteiro em 2121 mutantes e 2018 mortos (95,2%) e os fuzzers sem achado. As classes novas do ADR 0021 não derrubaram o total.

Quadragésima terceira etapa, 29/11/2026: segunda rodada do ADR 0021 (ver `docs/AVALIACAO_CRIPTO.md`). Destinos de chave de token (`signWith`, `setSigningKey`, `hmacShaKeyFor`, `Algorithm.HMAC256/384/512`) e `HttpServletResponse.addCookie` sem `setSecure` no método, só para cookie criado no método e com valor que não é a constante vazia (os dois refinamentos vieram dos falsos positivos vistos no Shepherd e no WebGoat). Juliet CWE-614 de 0 para 16 de 17 e total de 191 para 207 de 284 (falso positivo 12,0%, igual); WebGoat de 7 para 10 de 20 com 5 falsos positivos em 19; Shepherd inalterado (2 de 5, 0 de 19); Benchmark `securecookie` 36 de 36 sem falso positivo, SQL 0,425 e Juliet SQL 0,745 inalterados. Todos esses conjuntos passam a ser de ajuste; falta um conjunto nunca visto. Correção do pontuador, declarada. Gate sem o corpus local: Surefire 371, Failsafe 5, linhas 97,53%, branches 93,07% (a primeira rodada deu 92,95% e reprovou; dois ternários trocados por um `record` e um teste novo), SpotBugs 0. PIT nas classes novas: 125 mutantes, 107 mortos (85,6%); sobreviventes: os 10 da etapa 40 (limites e `constantLength >= 0`), 5 no limite de profundidade e passos de `createdHere`, `createdHere` devolvendo verdadeiro sempre quando a pilha é vazia, e 2 negações em `hasTarget` equivalentes (todo método com `addCookie` e `new Cookie` já tem uma chamada a `Cookie`). Não executado: revisão independente desta rodada, fuzzing e `Deep Checks` (dependem do push).

Quadragésima quarta etapa, 30/11/2026: CI do `f4e3e02` com success (Quality Gate e `Deep Checks`, execução 46343070819). Medida independente do ADR 0021 em conjunto nunca visto (`java-sec-code`, 24 linhas rotuladas às cegas), sem ajuste nos detectores nem nos pontuadores: 2 de 10 vulneráveis (segredo fixo, os dois métodos com `HMAC256` direto), 4 falsos positivos em 12 seguros (cookie apagado com `null` e demonstrações de XSS e CRLF), 1 `UNCLEAR` achado. Pontuação estrita por método, porque o fallback de linha de classe infla este resultado. Causas das perdas: constante em campo estático, `.password(...)` do Spring. Melhorias sugeridas e não aplicadas (null como valor vazio, destinos do Spring Security, constante de campo) para manter o conjunto independente. Nenhum código de produção mudou. Não executado: `Deep Checks` desta etapa (só documentação).

Quadragésima quinta etapa, 30/11/2026: caminho de arquivo e SSRF pelo motor de fluxo (ADR 0022). `SqlFlow` ganhou `family` (SQL, PATH, SSRF); `SqlFlowScanner` tem a tabela `OTHER_SINKS`, `familyOf`, `sinkIndexes` e `sinkKey` (resumos de destino por família, chave com `;`); `SqlFlowPass` propaga e emite por família; `SqlInjectionAnalyzer` gera o tipo e as limitações de cada família. Classes que só alcançam destinos de arquivo ou de requisição têm limite de retenção próprio. Medição sem ajuste (`docs/AVALIACAO_CAMINHO.md`): Benchmark `pathtraver` 50 de 133 e 23 de 135; Juliet CWE-23 e 36 662 de 888 e 24 de 888; código real 17 de 22 e 21 de 261 (limite superior). SQL inalterado: Benchmark 0,425, 14, 18 e 2 achados. Erro meu achado no caminho: o pontuador do Juliet SQL não reconhecia `_goodG2B`; o falso positivo é 2,7%, não 0,0% (erratum em `docs/AVALIACAO_SQLI.md`). Revisão independente (só leitura): cinco pontos corrigidos com teste (retenção, `URL` com várias `String`, modo de `RandomAccessFile`, asserções vazias, chave com `|`). Gate sem o corpus local: Surefire 382, Failsafe 5, linhas 97,50%, branches 93,19%, SpotBugs 0. PIT em `SqlFlowScanner`, `SqlFlowPass` e `SqlInjectionAnalyzer` (antes das correções do revisor): 433 mutantes, 408 mortos (94,2%); os 25 sobreviventes são os já julgados e nenhum está nos métodos novos; não repetido depois das correções. Não executado: `Deep Checks` desta etapa (depende do push).

Quadragésima sexta etapa, 30/11/2026: CI do `c8e296f` com success (Quality Gate nos quatro jobs; `Deep Checks`, execução 46466879870, PIT do projeto inteiro 2197 mutantes e 2079 mortos, 95%). Correções do motor (ADR 0023): `getHeaderNames` como entrada, codificadores base64 como propagadores de valor, e poda de `switch` por chave constante no `ConstantPruner` (texto literal, `String.charAt` com texto e índice constantes, `TABLESWITCH` e `LOOKUPSWITCH` trocados por `POP` e `GOTO`). Antes e depois em todos os conjuntos (`measure-all.sh`, fora do repositório): OWASP Benchmark SQL 0,425 para 0,625 (acerto 53,3% para 62,5%, falso positivo 10,8% para 0,0%) e `pathtraver` 0,206 para 0,602 (17,0% para 0,0%), ambos conjuntos de ajuste; Juliet (SQL, caminho, crypto), Shepherd, WebGoat atual, WebGoat 2016 e os achados de caminho, SSRF e SQL em código real, inalterados (nenhum vulnerável rotulado deixou de ser achado). Revisão independente (só leitura): nenhum defeito de lógica; testes do `switch` reforçados (cada destino carrega o parâmetro, um por vez; soma de constantes; variável com dois valores). Gate sem o corpus local: Surefire 392, Failsafe 5, linhas 97,52%, branches 93,23%, SpotBugs 0. PIT em `ConstantPruner` e `SqlFlowScanner`: 545 mutantes, 512 mortos (94%); sobreviventes novos da `ConstantPruner`: limite do `charAt` com índice igual ao tamanho (equivalente: a exceção é capturada e mantém os dois ramos), `POP` removido na troca do `switch` e os três já julgados (`returnOperation`, `ternaryOperation`, `getSize`). Não executado: `Deep Checks` desta etapa (depende do push).

Quadragésima sétima etapa, 30/11/2026: CI do `0441b98` com success (Quality Gate nos quatro jobs; `Deep Checks`, execução 46507095077, PIT do projeto inteiro 2235 mutantes e 2113 mortos, 95%). Injeção de comando e conteúdo de vetores e listas (ADR 0024): família `COMMAND` (`Runtime.exec`, `ProcessBuilder.<init>` e `command`), achado `COMMAND_INJECTION_CANDIDATE`; um vetor ou uma lista criados no método têm a origem dos valores guardados neles, só quando são o próprio argumento do destino (`Taint.contents`, `contents`, `creationsOf`, `readContainer`); `Paths.get(base, String...)` passou a ser seguido. Tropeço registrado: a primeira versão aplicava o conteúdo a qualquer contêiner e os falsos positivos do Benchmark voltaram (SQL 0,0% para 14,2%, caminho 0,0% para 14,8%); corrigido restringindo ao destino, e o `cmdi` passa a ser conjunto de ajuste. Medição (`docs/AVALIACAO_COMANDO.md`): Benchmark `cmdi` 77 de 126 e 0 de 125; Juliet CWE-78 331 de 444 e 12 de 444; código real 9 de 10 e 1 de 3 (15 ocorrências). SQL, caminho, SSRF e crypto idênticos aos da etapa anterior em todos os conjuntos (`measure-all.sh`). Revisão independente (só leitura): nenhum defeito de lógica; um teste fraco (agora usa um destino de vetor cujo elemento vem de `list.get` e de `array[i]`) e um defeito raro corrigidos com teste (marcador de parâmetro no índice 0 de `creationsOf`). Gate sem o corpus local: Surefire 410, Failsafe 5, linhas 97,48%, branches 93,01% (a primeira rodada deu 92,8%, 92,79% e 92,96% e reprovou; simplificados os donos de `add` e acrescentados testes dos ramos novos), SpotBugs 0. PIT em `SqlFlowScanner`, `SqlFlowPass` e `SqlInjectionAnalyzer`: 501 mutantes, 468 mortos (93,4%); os sobreviventes novos são limites de profundidade, `tick()` e o retorno vazio no corte de `creationsOf`, e `length > 0` de `familyOf` (equivalente: sem argumento de destino nada é acusado). Não executado: `Deep Checks` desta etapa (depende do push).

Quadragésima oitava etapa, 30/11/2026: CI do `ca6702b` com success: `Java Quality Gate` nos quatro jobs e `Deep Checks` (execução 46513443278) com PIT do projeto inteiro em 2281 mutantes e 2156 mortos (95%) e os fuzzers sem achado. Injeção de comando (ADR 0024), caminho e SSRF (ADR 0022) e as correções do motor (ADR 0023) estão no `main` com o CI verde.

Quadragésima nona etapa, 30/11/2026: medida independente em quatro projetos nunca vistos (`docs/AVALIACAO_INDEPENDENTE.md`): `dvja` 0 de 5, `spring-petclinic`, `jpetstore-6` e `kafdrop` com 1 falso positivo em 138 classes. A partir dela, ADR 0025: propriedades preenchidas pelo framework (Struts 2 e Struts 1) como entrada, com a cadeia de classes ligadas calculada em `SqlFlowPass.requestBound` e os getters recalculados em `resummarize`; e funções de resumo de texto de biblioteca em `SecurityScanner.LIBRARY_DIGESTS`. Resultado: `dvja` de 0 para 5 de 5 (agora conjunto de ajuste), os conjuntos de antes e os três projetos comuns idênticos (`measure-all.sh`). Revisão independente (só leitura): três defeitos confirmados e corrigidos com teste (um campo qualquer escrito por um setter virava entrada; a cadeia de classes ligadas era quadrática num artefato hostil; faltavam `getMd5Digest`, `getShaDigest` e `getSha1Digest`), mais testes fracos reforçados. Gate sem o corpus local: Surefire 424, Failsafe 5, linhas 97,47%, branches 93,01% (reprovou cinco vezes entre 92,8% e 92,97% antes de passar; ramos redundantes retirados e testes acrescentados), SpotBugs 0. PIT em `SqlFlowScanner`, `SqlFlowPass` e `SecurityScanner` **antes** das correções da revisão: 651 mutantes e 598 mortos (92%); **não repetido sobre a versão final**, porque o sistema encerrou o processo por falta de memória. Não executado: o PIT final, `Deep Checks` e fuzzing desta etapa (dependem do push).

Quinquagésima etapa, 01/12/2026: CI do `6ce556a` com success: `Java Quality Gate` nos quatro jobs e `Deep Checks` (execução 46562929261) com PIT do projeto inteiro em 2321 mutantes e 2188 mortos (94,3%), o que cobre o PIT final que não pôde rodar localmente por falta de memória, e os fuzzers sem achado. Propriedades ligadas pelo framework e resumos de biblioteca (ADR 0025) estão no `main` com o CI verde.

Quinquagésima primeira etapa, 01/12/2026: listas e mapas com estado conhecido (ADR 0027), depois de uma especificação própria e de um levantamento dos dois idiomas do Benchmark (lista com `remove`, mapa com chave literal). `SqlFlowScanner.knownRead` simula o contêiner em linha reta (`applyStore`, `straight`) quando foi criado no método, é uma única criação, não há desvio, `switch`, rótulo alvo de salto nem embaralhamento de pilha no trecho, só há operações conhecidas e o contêiner não escapa (nem por lambda); em qualquer dúvida a leitura cai no comportamento anterior. Benchmark (ajuste), falso positivo mantido em 0,0%: SQL 0,625 para 0,820, caminho 0,602 para 0,782, comando 0,611 para 0,865; Juliet, Shepherd, WebGoat, `java-sec-code`, `dvja`, `kafdrop`, petclinic e jpetstore idênticos. Revisão independente (só leitura): duas falhas de solidez corrigidas com teste (lambda que captura o contêiner; `SWAP` e variantes de `DUP` escondendo uma operação, que poderia fazer o modelo nomear um valor já retirado e gerar falso positivo), mais testes fracos reforçados. Gate sem o corpus local: Surefire 449, Failsafe 5, branches 93,13% (reprovou cinco vezes entre 92,18% e 92,99% antes de passar; ramos redundantes retirados, testes acrescentados e a causa descoberta: o `ConstantPruner` do próprio NEXUS trocava por `GOTO` os `switch` de chave constante dos testes), SpotBugs 0. **Não executado:** a medição completa depois das correções da revisão (o sistema encerrou o processo por falta de memória, e não repeti por conta própria), o PIT desta etapa e o `Deep Checks`. Os números acima são da versão anterior às duas correções do revisor.

Quinquagésima segunda etapa, 01/12/2026: CI do `654920e` com success: `Java Quality Gate` nos quatro jobs e `Deep Checks` (execução 46578387237) com PIT do projeto inteiro em 2441 mutantes e 2287 mortos (93,7%) e os fuzzers sem achado. Listas e mapas com estado conhecido (ADR 0027) estão no `main` com o CI verde. Continua pendente a medição completa depois das duas correções da revisão (lambda que captura o contêiner e embaralhamento de pilha).

Quinquagésima terceira etapa, 01/12/2026: a medição completa foi repetida depois das duas correções da revisão do ADR 0027 (lambda que captura o contêiner e embaralhamento de pilha), com o `measure-all.sh` em todos os conjuntos: **idêntica** à anterior (Benchmark SQL 0,820, caminho 0,782, comando 0,865, todos com falso positivo 0,0%; Juliet, Shepherd, WebGoat, `java-sec-code`, `dvja`, `kafdrop`, petclinic e jpetstore sem mudança). A pendência da etapa 51 fica encerrada: as correções de solidez não custaram acerto.
