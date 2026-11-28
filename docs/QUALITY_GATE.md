# Quality gate do NEXUS

Primeira etapa da esteira descrita em `Java_Engineering_Harness_Claude_Quality_Gates.md` (fases 1 e parte da 3 do
roteiro daquele documento), aplicada dentro do próprio NEXUS. Medições de 26/11/2026, JDK 21.0.10, Windows 11, sobre a
árvore de trabalho (o repositório ainda não tem commit, então não há revisão para citar).

## Como rodar

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\ms-21.0.10"
.\scripts\quality-gate.ps1        # Linux: ./scripts/quality-gate.sh
```

O script chama `mvnw -B -ntp clean verify` e devolve o código de saída do Maven. Todos os gates abaixo estão ligados
à fase `verify`; não há etapa fora do build.

## Gates ligados ao build

| Gate | Ferramenta | Regra | Estado em 26/11/2026 |
|---|---|---|---|
| JDK e Maven | Enforcer 3.7.0 | JDK >= 21, Maven >= 3.9 | PASSED |
| Compilação | compiler 3.16.0 | `-Xlint:all` | PASSED |
| Testes unitários | Surefire 3.6.1 | zero falhas | PASSED, 152 testes |
| Testes de integração | Failsafe 3.6.1 | zero falhas | PASSED, 4 testes |
| Arquitetura | ArchUnit 1.5.1 | 8 regras em `ArchitectureTest` | PASSED |
| Cobertura de linhas | JaCoCo 0.8.16 | >= 97% | PASSED, 97,33% (2773 de 2849) |
| Cobertura de branches | JaCoCo 0.8.16 | >= 93% | PASSED, 94,15% (1271 de 1350) |
| Bugs e segurança | SpotBugs 4.10.5.0 + FindSecBugs 1.14.0 | zero achados, esforço máximo, prioridade média ou maior | PASSED, 0 achados em 87 classes |
| Formatação | Spotless 3.12.0 | sem imports não usados, sem espaço no fim da linha, LF, nova linha final | PASSED, 106 arquivos |

Os limites de cobertura ficam em `coverage.line.minimum` e `coverage.branch.minimum` no `pom.xml`. São um ratchet:
foram fixados logo abaixo do valor medido e só podem subir. Começaram em 90% e 80%, subiram para 93% e 86% com os testes
de entrada malformada e para 94% e 87% com os testes diretos do parser. A margem de branches é de 0,40 ponto
(3 branches em 970).

A cobertura vem só dos testes unitários. Os testes de integração rodam o JAR em outro processo e não entram na
medição.

## Baseline antes das mudanças

| Medida | Valor |
|---|---|
| Testes | 54 unitários + 4 de integração, todos passando |
| Linhas | 91,5% |
| Branches | 80,0% |
| SpotBugs | 68 achados, todos `EI_EXPOSE_REP` ou `EI_EXPOSE_REP2` em 13 records |

Cobertura por pacote depois das mudanças:

| Pacote | Linhas | Branches |
|---|---:|---:|
| `analysis` | 100,0% | 96,2% |
| `application` | 90,2% | 88,3% |
| `archive` | 99,7% | 97,4% |
| `bytecode` | 99,3% | 94,1% |
| `cli` | 91,3% | 88,8% |
| `domain` | 100,0% | 96,4% |
| `export` | 97,4% | 89,8% |
| `infrastructure` | 89,0% | 86,8% |

## O que foi corrigido para o gate passar

- **Teste intermitente.** `DependencyTest.t12` falhou na primeira execução do baseline. `JarBuilder` gravava cada
  entrada com a hora do relógio; o teste monta a mesma biblioteca duas vezes e compara o SHA-256, e as duas montagens
  caíram em segundos diferentes. As entradas agora têm data fixa.
- **Records com coleções mutáveis (os 68 achados).** Os 13 records guardavam a lista, o mapa ou o array recebido.
  Agora copiam no construtor e expõem só coleções de leitura; `ClassEntry` copia o array na entrada e na saída.
  Nenhuma supressão foi usada. `ImmutabilityTest` cobre o comportamento.
- **Manifest.** O mapa de atributos compara nomes sem diferenciar maiúsculas. A primeira versão da cópia perdia isso
  e `ReviewRegressionTest` acusou. O tipo passou a ser `SortedMap` e a cópia preserva o comparador.
- **`quality-gate.ps1`.** No PowerShell 5.1 com saída redirecionada, um aviso do Maven no stderr abortava o script.

## Segunda rodada: testes de entrada malformada

`ArchiveUnitsTest` (9 testes) cobre as funções puras que interpretam nomes de entrada e bytes de ZIP.
`MalformedInputTest` (7 testes) cobre cabeçalhos de classe quebrados, metadados ilegíveis ou grandes demais, biblioteca
aninhada hostil e os formatos de valor de anotação (fixtures `fixtures.meta.Rich` e `RichUser`).

Defeito encontrado e corrigido: uma classe de versão acima da suportada saía como "class file is malformed". O código
procurava a mensagem "Unsupported class file major version", mas o ASM 9.11.1 escreve "Unsupported class file version
N.M", então o diagnóstico específico nunca era emitido. Agora sai "class file major version 99 is not supported by the
bundled ASM".

## Terceira rodada: o parser chamado diretamente

`ClassFileParserTest` (9 testes) chama `ClassFileParser` sem passar pelo JAR. A fixture `fixtures.meta.Instructions`
traz as instruções que faltavam (`tableswitch`, `lookupswitch`, `multianewarray`, `iinc`, `bipush`, `finally`,
concatenação por `invokedynamic`, anotação em campo). Três classes são montadas com o `ClassWriter` do ASM, porque
nenhum compilador as produz: anotação aninhada em 16 e 17 níveis, classe sem superclasse e campo com descritor inválido.
Os tetos de strings retidas e de chamadas agora têm teste que confere o corte e o sinal `exceeded`.

`bytecode` foi de 84,7% para 92,9% de branches (79 de 85). Os 6 restantes são defesas que o ASM nunca aciona:
`visit` sempre é chamado, o array de interfaces nunca é nulo, só existem quatro opcodes de invocação e valores de
anotação nunca chegam nulos. Ficam como estão; removê-las trocaria uma garantia por um número.

## Revisão independente

Um agente separado, só com leitura e sem acesso a build, revisou as mudanças das três rodadas. Veredito: `APPROVED`,
sem achado `CRITICAL` ou `HIGH`. Os dois achados `MEDIUM` foram reproduzidos com teste que falhava e depois corrigidos.

| Achado | Severidade | Estado |
|---|---|---|
| Entrada com nome terminado em `/` podia carregar conteúdo que era descompactado sem entrar em `maxTotalBytes` | MEDIUM | Corrigido: o conteúdo é lido e contado. Dois testes em `MalformedInputTest` |
| Contagem de entradas `0xFFFF` (ZIP64) desligava a conferência de entradas escondidas sem diagnóstico | MEDIUM | Corrigido: novo diagnóstico de erro `ARCHIVE_ENTRY_COUNT_UNVERIFIED`, no artefato e em biblioteca aninhada. Dois testes |
| `duplicateEntries` perdia a ordenação em `Set.copyOf` | LOW | Corrigido: o conjunto ordenado é passado direto |
| Teste do registro final de ZIP passava mesmo sem a checagem que dizia cobrir | LOW | Corrigido: o chamariz agora fica no comentário do registro genuíno |
| `maxEntries` soma as entradas das bibliotecas aninhadas mesmo sem `--include-libs` | LOW | Corrigido: o limite passou a valer por arquivo. Biblioteca que estoura é cortada com `LIMIT_ENTRIES` no caminho dela e a leitura do arquivo externo continua. O total segue contido por `maxTotalBytes` e pelo prazo |
| Cópia defensiva de `Map<String,Object>` é rasa | LOW | Corrigido: `Snapshots.copyOfValues` copia listas e mapas aninhados em `AnnotationInfo` e `Finding` |
| `ImmutabilityTest` só prova a cópia em 1 dos 13 records | LOW | Corrigido: os 13 records são construídos com coleções mutáveis, as origens são esvaziadas e o record tem de continuar igual e somente leitura |
| `-DskipTests` pula JaCoCo e ArchUnit com build verde; `-Xlint:all` não barra warning | LOW | Aberto: o script do gate não usa essas flags |
| Texto da exceção do ASM usado para reconhecer versão não suportada | INFO | Aberto: coberto por teste, cai em "malformed" se mudar |

Limite conhecido que continua: o registro ZIP64 não é lido. Um arquivo que o usa sai sempre como parcial.

## Varredura de segredos e de dependências

Roda fora do Maven, com `scripts/security-scan.ps1`. Os binários ficam em `.tools/`, que não é versionada.

| Ferramenta | Versão | Origem | Conferência |
|---|---|---|---|
| Gitleaks | 8.30.1 | release oficial `gitleaks/gitleaks` | SHA-256 do zip conferido com `gitleaks_8.30.1_checksums.txt` |
| OSV-Scanner | 2.7.1 | release oficial `google/osv-scanner` | SHA-256 do executável conferido com `osv-scanner_SHA256SUMS` |

Para obter de novo: `gh release download <tag> -R <repositório>` com o binário de Windows x64 e o arquivo de checksums,
e conferir com `sha256sum -c` antes de usar.

Resultado em 27/11/2026: Gitleaks sem achados; OSV-Scanner sem vulnerabilidades conhecidas nos 7 pacotes do `pom.xml`.
O OSV consulta o serviço osv.dev enviando nome e versão das dependências, que são públicas.

No CI, o job `security-scan` baixa os mesmos releases para Linux e só os executa se o SHA-256 bater com o valor
gravado no workflow. O Gitleaks varre o histórico inteiro (`fetch-depth: 0`).

O Gitleaks acusou dois falsos positivos na primeira execução, liberados em `.gitleaks.toml` por caminho e valor exato:
a chave de exemplo no texto da Skill `security-audit` e a constante `CONTRACT_API` de `Fixtures.java`, que guarda o
caminho de uma fixture. As regras padrão continuam ligadas.

## Mutation testing (PIT)

Fica no perfil Maven `mutation`, fora do `verify`, porque leva cerca de 16 minutos no projeto inteiro (980 s na última medição). Cobre todos os pacotes
de `dev.nexus`.

```powershell
.\mvnw.cmd -B -ntp -Pmutation "-Djacoco.skip=true" test-compile org.pitest:pitest-maven:mutationCoverage
```

PIT 1.30.2 com `pitest-junit5-plugin` 1.2.3 (ambos Apache 2.0); o plugin funcionou com JUnit 6.1.3. Relatório em
`target/pit-reports/`.

| Medição em 27/11/2026 | Mutantes mortos | Total | Taxa |
|---|---:|---:|---:|
| Primeira execução | 304 | 385 | 79% |
| Depois de 21 testes novos | 366 | 385 | 95% |

Depois o perfil passou a cobrir também `dev.nexus.analysis`:

| Medição em 27/11/2026 | Mutantes mortos | Total | Taxa |
|---|---:|---:|---:|
| `analysis`, primeira execução | 165 | 217 | 76% |
| `analysis`, depois de 15 testes novos (`AnalysisUnitsTest`) | 205 | 217 | 94% |
| Os três pacotes juntos | 575 | 602 | 96% |

Em `analysis` os sobreviventes mostraram que nenhum teste notaria se o `id` de um achado ignorasse listas e mapas
dentro do valor, se a detecção de anotações transacionais e de query fosse removida, ou se sumissem os diagnósticos
de mapeamento múltiplo, conflito de `value` e `path` no tipo, anotação composta, herança e rotas programáticas.
Os 15 testes passaram de primeira: o comportamento estava certo, só não era conferido.

Por fim o perfil passou a cobrir o projeto inteiro (`dev.nexus.*`):

| Medição em 27/11/2026 | Mutantes mortos | Total | Taxa |
|---|---:|---:|---:|
| `application`, `export`, `cli`, `infrastructure` e `domain`, primeira execução | 295 | 489 | 60% |
| Projeto inteiro, depois de `GoldenReportTest`, `LimitsAndCliUnitsTest` e `DeadlineTest` | 1027 | 1091 | 94% |

Os 60% vinham quase todos dos exportadores: os testes conferiam que JSON, Markdown e GraphML eram válidos e
escapados, mas não o conteúdo, e dava para remover seções inteiras do relatório sem falha. `GoldenReportTest`
monta um resultado à mão, exporta nos três formatos e compara byte a byte com os arquivos de
`src/test/resources/dev/nexus/golden/`. Depois de uma mudança intencional de formato, rodar o teste uma vez com
`-Dnexus.golden.update=true`, ler o diff dos arquivos e commitá-los junto com a mudança. Os arquivos trazem a
versão da ferramenta, então mudam a cada versão.

O PIT também mostrou código morto: o corte de referências de chamada em `ArtifactAnalyzer.assemble` nunca
acontecia, porque há uma referência por ponto de chamada e o teto já é aplicado na leitura das classes
(`ParseBudget`). O trecho foi removido; `ReviewRegressionTest` e `RobustnessTest` continuam conferindo que o
resultado respeita `maxCallEdges` e sai marcado como parcial.

Os alvos podem ser trocados na linha de comando, por exemplo `"-DtargetClasses=dev.nexus.archive.*"`, para uma
rodada rápida em um pacote.

O build do perfil falha abaixo de 93% (`mutationThreshold`), medido no projeto inteiro, pela mesma regra de ratchet da cobertura.

O que os 75 sobreviventes da primeira execução mostraram, com cobertura de linhas já em 97% nesses pacotes:

- Nenhum teste conferia a lista de tipos referenciados por origem, nem o ordinal das instruções, nem os nomes dos
  modificadores. Apagar qualquer `addInternal` ou `add` de `Modifiers` não quebrava nada.
- Os `drain` das entradas puladas podiam ser removidos sem falha. É a mesma classe de defeito que a revisão achou na
  entrada-diretório: bytes lidos fora da contagem.
- O diagnóstico `ARCHIVE_READ_FAILED` não tinha nenhuma asserção.

Sobraram 19 (16 sobreviventes e 3 sem cobertura). Os que valem um teste futuro: `pom.properties` duplicado no nível
superior, biblioteca aninhada que quebra no meio da leitura e o prazo checado dentro de biblioteca. O resto é fronteira
equivalente (`>` contra `>=` em comprimentos) ou contador que nenhuma saída expõe. O teste de duplicata dentro de
biblioteca foi escrito depois da última medição e ainda não entrou na taxa.

## Fuzzing (Jazzer)

`HostileInputFuzzTest` tem três alvos: `classBytes` entrega bytes a `ClassFileParser`; `archiveBytes` grava os bytes
num arquivo temporário e chama `ArtifactAnalyzer`; `archiveStream` entrega os bytes direto a `ArchiveScanner`, da
memória, e confere que nenhuma classe entregue tem nome inseguro, que o total entregue respeita `maxTotalBytes` e que
toda leitura interrompida deixa diagnóstico de erro. As únicas falhas aceitas são `ClassParseException` e
`InputRejectedException`. Jazzer 0.30.0 (Apache 2.0), dependência de teste; funcionou com JUnit 6.1.3.

- No `mvn verify`, os alvos só reexecutam as sementes de `src/test/resources/dev/nexus/HostileInputFuzzTestInputs/`
  (10 execuções, sem mutação). É determinístico.
- Para mutar de verdade: `.\scripts\fuzz.ps1 <alvo> [duração]`, por exemplo `.\scripts\fuzz.ps1 archiveStream 10m`.
  O padrão é 60 segundos. No CI, roda uma vez por semana (ver "Execução agendada").
- O corpus que o Jazzer acumula fica em `.cifuzz-corpus/`, fora do Git. Se essa pasta existir, o `verify` a reexecuta
  também, o que muda a contagem de testes e a cobertura local; os números deste documento foram medidos sem ela.

Resultado em 27/11/2026:

| Alvo | Execuções em 60 s | Achados |
|---|---:|---|
| `classBytes`, primeira rodada | 354 mil em 30 s | 1: `AssertionError` do ASM |
| `classBytes`, depois da correção | 440 mil | 0 |
| `archiveBytes` | 837 | 0 |

Rodada longa, mesma data:

| Alvo | Duração | Execuções | Achados |
|---|---:|---:|---|
| `archiveStream` | 10 min | 3,37 milhões | 0 |
| `classBytes` | 10 min | 12,7 milhões | 0 |
| `archiveBytes` | 5 min | 6,4 mil | 0 |

Defeito encontrado e corrigido: uma anotação cujo tipo é um descritor de método (`()V`) faz o ASM lançar
`AssertionError`. O parser só capturava `RuntimeException` e `StackOverflowError`, e o analisador só captura
`ClassParseException`, então uma única classe hostil derrubava a análise inteira em vez de gerar
`CLASS_PARSE_FAILED`. Agora o parser converte o erro em "class file is malformed (AssertionError)". A entrada que
quebrou virou semente, e há um teste em `ClassFileParserTest` que monta o caso à mão.

Limite: `archiveBytes` faz poucas execuções por segundo porque grava arquivo em disco a cada entrada. O caminho que
só ele exercita (conferência do diretório central contra as entradas lidas) continua pouco explorado; o resto do
leitor de ZIP é coberto por `archiveStream`.

## Execução agendada (Deep Checks)

`.github/workflows/deep-checks.yml` roda toda segunda-feira às 06:00 UTC e também por disparo manual
(`gh workflow run deep-checks.yml -f fuzz_duration=5m`). Tem quatro jobs em Linux com JDK 21: o PIT no projeto
inteiro e um job de fuzzing por alvo, 5 minutos cada por padrão. A duração aceita de segundos a 1 hora e é
validada antes de chegar ao Maven.

Se o PIT ficar abaixo do limite ou o Jazzer achar uma entrada que quebra uma garantia, o job falha. O relatório do
PIT é publicado como artefato `pit-report`; uma entrada encontrada pelo fuzzing sai no artefato
`fuzz-findings-<alvo>` e deve ser tratada como dado hostil: vira semente e teste, nunca é executada.

Primeira execução, em 27/11/2026 (disparo manual, commit `b1ecf4e`), tudo com sucesso:

| Job | Duração | Resultado |
|---|---:|---|
| PIT | 8 min 13 s | 1023 mortos de 1088 (94%) |
| `classBytes` | 5 min 35 s | 24,8 milhões de execuções, 0 achados |
| `archiveStream` | 5 min 26 s | 7,7 milhões de execuções, 0 achados |
| `archiveBytes` | 5 min 25 s | 760 mil execuções, 0 achados |

Segunda execução, em 28/11/2026 (disparo manual com 3 minutos de fuzzing, commit `e5d983a`, já com `diff` e
`decompile`), tudo com sucesso: PIT em 12 min 7 s, 1330 mortos de 1402 (95%); 10,9 milhões de execuções em
`classBytes`, 2,4 milhões em `archiveStream` e 377 mil em `archiveBytes`, sem achados.

Com o projeto maior, são cerca de 31 minutos de GitHub Actions por semana (eram 27; cada job arredonda para cima). O GitHub desliga agendamentos
de repositório sem atividade por 60 dias; nesse caso basta reativar o workflow na aba Actions.

O total de mutantes caiu de 1091 para 1088 porque o trecho morto de `ArtifactAnalyzer` foi removido.

## Regras de arquitetura

`ArchitectureTest` lê as classes de produção compiladas e verifica:

1. `domain` não depende de nenhum outro pacote do projeto.
2. `archive` e `bytecode` não conhecem `analysis`, `application`, `cli` nem `export`.
3. `analysis` e `export` não conhecem `application` nem `cli`.
4. `export` não conhece `analysis`, `archive` nem `bytecode`.
5. Só `cli` depende do picocli.
6. Não há ciclos entre pacotes.
7. Nenhuma classe usa `ClassLoader`, `Class.forName`, `ObjectInputStream`, `ProcessBuilder`, `Runtime`,
   `MethodHandles.Lookup`, `java.net`, `javax.script`, `java.rmi` ou `java.lang.reflect`.
8. Um teste de controle confirma que as regras enxergam pelo menos 60 classes, para não passarem no vazio.

Exceção única na regra 7: `java.lang.reflect.Array`, que `ClassFileParser` usa para ler arrays primitivos que o ASM
entrega como valor de anotação. Não toca em classes do artefato analisado.

## Gates do documento que ainda não existem aqui

| Gate | Estado | Motivo |
|---|---|---|
| Branches >= 90% em parsers | PASSED | `archive` 97,4% e `bytecode` 92,9% |
| Segredos (Gitleaks) | PASSED | job `security-scan` do CI e `scripts/security-scan.ps1`; fora do `mvn verify` |
| Dependências vulneráveis (OSV-Scanner) | PASSED | job `security-scan` do CI e `scripts/security-scan.ps1`; fora do `mvn verify` |
| Mutation testing (PIT) | PASSED | perfil `mutation`, 94% no projeto inteiro; fora do `mvn verify`; semanal no workflow `Deep Checks` |
| Fuzzing (Jazzer) | PASSED | sementes no `mvn verify`; mutação com `scripts/fuzz.ps1` e semanal no workflow `Deep Checks` |
| Duplicação de código novo | SKIPPED | sem ferramenta de medição (PMD CPD ou SonarQube) |
| CI | PASSED | Temurin em matriz: Linux com JDK 21, Linux com JDK 25 e Windows com JDK 21. `./mvnw -B -ntp clean verify` com sucesso nos três, nenhum teste pulado. O código continua compilado para Java 21 |
| Revisão independente desta etapa | SKIPPED | agente `code-reviewer` criado, ainda não usado sobre estas mudanças |

As actions do workflow estão fixadas por SHA de commit: `checkout` v7.0.1, `setup-java` v6.3.0 e `upload-artifact`
v7.0.2.

No JDK 25 o build passa, mas duas bibliotecas de build e teste emitem aviso de API que o Java vai remover: o Jazzer
(`sun.misc.Unsafe::objectFieldOffset` e carga de biblioteca nativa sem `--enable-native-access`) e o Spotless
(`sun.misc.Unsafe::staticFieldBase`). Nenhuma está no JAR do NEXUS. Quando um JDK futuro bloquear essas chamadas, é
preciso atualizar as duas.

## Extensões do Claude Code no repositório

| Arquivo | Papel |
|---|---|
| `.claude/agents/code-reviewer.md` | revisor somente leitura (Read, Grep, Glob) |
| `.claude/skills/quality-pipeline/SKILL.md` | passo a passo da esteira; só roda quando você invoca `/quality-pipeline` |
| `.claude/skills/binary-parser-review/SKILL.md` | lista de verificação para mudanças em `archive` e `bytecode` |

Oito Skills Java de terceiros foram instaladas depois, a pedido; procedência e ressalvas em `docs/SKILLS_CATALOG.md`.

## Próximas etapas sugeridas

1. Repetir a rodada longa de fuzzing antes de cada versão.
2. Atualizar versão e checksum dos scanners no workflow quando sair release novo (hoje é manual).
3. Testes diferenciais contra `javap` e `jdeps` do JDK.
