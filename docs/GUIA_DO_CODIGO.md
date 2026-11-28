# Guia do código — o que cada rotina faz

Este guia percorre as pastas do repositório e explica a responsabilidade de cada arquivo e de suas rotinas
principais. Serve para localizar onde mexer. As decisões de projeto estão em `02_ARQUITETURA.md` e o estado da
implementação em `IMPLEMENTATION_STATUS.md`.

## Como ler

O caminho de uma análise atravessa as pastas nesta ordem:

```text
cli  →  application  →  archive  →  bytecode  →  analysis  →  export
                  (domain e infrastructure são usados por todas)
```

1. `cli` recebe o comando e as opções.
2. `application` valida o arquivo e coordena as etapas.
3. `archive` percorre o JAR e entrega os bytes de cada classe.
4. `bytecode` transforma esses bytes no modelo de classes.
5. `analysis` tira conclusões do modelo: chamadas, endpoints, dependências, indicadores.
6. `export` grava JSON, Markdown e GraphML.

Todo o código de produção fica em `src/main/java/dev/nexus/`.

---

## Raiz do repositório

| Arquivo | Responsabilidade |
|---|---|
| `pom.xml` | Build Maven: dependências, versões, Java 21, empacotamento do JAR executável e testes de integração |
| `mvnw`, `mvnw.cmd`, `.mvn/` | Maven Wrapper: roda o build sem Maven instalado, baixando a versão 3.9.12 |
| `README.md` | Como compilar, usar a CLI, o que é analisado e as limitações |
| `CLAUDE.md` | Regras permanentes do projeto para o assistente de código |
| `PROMPT_CLAUDE.md` | O pedido original de implementação do MVP |
| `.gitignore` | Tira do Git a pasta `target/`, `.vendor/` e arquivos de IDE |
| `scripts/baixar-referencias.ps1` | Clona repositórios de referência em `.vendor/refs`. Opcional e ainda não executado |
| `src/main/resources/nexus.properties` | Guarda a versão do projeto, preenchida pelo Maven no build |

### Pasta `docs/`

| Arquivo | Conteúdo |
|---|---|
| `01_ESPECIFICACAO.md` | Requisitos R01 a R08, contrato da CLI, modelo de evidência e limites |
| `02_ARQUITETURA.md` | Estrutura de pacotes, pipeline e decisões ADR-001 a 005 |
| `03_TESTES_E_ACEITE.md` | Casos T01 a T18 e a definição de pronto |
| `04_ROADMAP.md` | Marcos do NEXUS e os projetos futuros HYDRA e CERBERUS |
| `05_REFERENCIAS_E_SKILLS.md` | Links de documentação e Skills externas opcionais |
| `IMPLEMENTATION_STATUS.md` | O que foi feito, o que foi executado, revisão e pendências |
| `QUALITY_GATE.md` | Gates ligados ao build, baseline medido, regras de arquitetura e pendências |
| `GUIA_DO_CODIGO.md` | Este arquivo |
| `examples/demo-boot-app/` | Relatórios reais gerados a partir da fixture do projeto |

---

## `cli/` — linha de comando

Traduz argumentos em uma análise e o resultado em saída e código de retorno. É a única pasta que conhece o picocli.

### `NexusCli`
Comando raiz e ponto de entrada do programa.

| Rotina | O que faz |
|---|---|
| `main(args)` | Cria as saídas em UTF-8 e encerra o processo com o código devolvido por `run` |
| `run(args, out, err)` | Monta o picocli, desliga cores, registra o tratamento de exceções e executa. É o que os testes chamam |
| `run()` | Executado quando nenhum subcomando é informado: devolve erro de uso |
| `utf8(descriptor)` | Cria um `PrintWriter` UTF-8 sobre a saída padrão ou de erro |
| `Version.getVersion()` | Fornece o texto de `--version` |

O tratamento de exceções converte `InputRejectedException` em código 4, `OutputRefusedException` em 2 e qualquer
outra em 1. As constantes `EXIT_*` definem os cinco códigos.

### `AnalysisCommand`
Classe base dos quatro subcomandos. Declara o parâmetro `<file>` e as opções comuns (`--target-java`,
`--include-libs` e os limites).

| Rotina | O que faz |
|---|---|
| `analyze()` | Chama o `ArtifactAnalyzer` com as opções montadas |
| `finish(result)` | Imprime até 25 diagnósticos e uma linha de resumo em STDERR; devolve 3 se parcial, 0 se completo |
| `out()` | Devolve a saída padrão configurada |
| `options()` | Converte as opções da linha de comando em `AnalysisOptions`; valor inválido vira erro de uso |

### `AnalyzeCommand`
Subcomando `analyze`. Decide quais formatos gerar, confere **antes da análise** se os destinos podem ser gravados,
roda a análise, exporta e grava `nexus-report.json`, `nexus-report.md` e `nexus-callgraph.graphml`.

### `InspectCommand`
Subcomando `inspect`. Imprime uma visão em linhas separadas por tabulação.

| Rotina | O que faz |
|---|---|
| `call()` | Roda a análise e imprime a visão escolhida: classes, endpoints, dependências ou chamadas |
| `line(out, cells...)` | Junta as colunas com tabulação, tornando visíveis os caracteres de controle |
| `text(value)` | Troca `null` por `unknown` |

A classe interna `View` agrupa as quatro opções de visão, que são mutuamente exclusivas.

### `GraphCommand`
Subcomando `graph`. Roda a análise, monta o grafo de chamadas e grava um arquivo GraphML.

### `ReportCommand`
Subcomando `report`. Roda a análise e grava um único relatório, em Markdown ou JSON.

### `DiffCommand`
Subcomando `diff`. Analisa dois artefatos, compara os resultados com `ArtifactComparator` e grava a comparação.

### `DecompileCommand`
Subcomando `decompile`. Valida os nomes de classe (viram nomes de arquivo), reúne os bytes com
`ClassFileCollector`, decompila com `DecompileService` e grava um `.java` por classe, com um cabeçalho que diz o
que o texto é. `validClassName` é a validação escrita à mão que substituiu uma expressão regular.

---

## `application/` — orquestração

### `ArtifactAnalyzer`
Coordena o pipeline inteiro. É a porta de entrada da biblioteca.

| Rotina | O que faz |
|---|---|
| `analyze(file, options)` | Valida, calcula o hash, identifica o formato pela assinatura e despacha para class file ou archive |
| `analyzeClassFile(...)` | Trata um `.class` isolado: lê, faz o parse e monta o resultado sem manifest |
| `analyzeArchive(...)` | Trata um JAR: confere o fim do diretório central, percorre as entradas, compara contagens e seleciona classes |
| `parseEntry(...)` | Recebe cada classe do scanner e faz o parse; falha vira o diagnóstico `CLASS_PARSE_FAILED` |
| `select(...)` | Descarta duplicatas, aplica a seleção multi-release, detecta a mesma classe em duas entradas e ajusta a origem |
| `assemble(...)` | Monta o índice, roda as análises, ordena, aplica os cortes de saída e cria o `AnalysisResult` |
| `budget(limits)` | Cria o orçamento de call sites e strings |
| `reportBudget(...)` | Emite `OUTPUT_TRUNCATED` se o orçamento estourou |
| `validate(file, limits)` | Confere existência, tipo, permissão de leitura e tamanho máximo |
| `readHead(file)` | Lê os 4 primeiros bytes |
| `isClassFile(head)` | Verifica a assinatura `CAFEBABE` |

### `InputRejectedException`
Sinaliza que a entrada não pode gerar resultado utilizável. A CLI a converte em código 4.

---

## `domain/` — modelo de dados

Records imutáveis e enums. Não têm lógica de análise e não dependem de ASM, Jackson nem picocli.

### Configuração

| Arquivo | Representa |
|---|---|
| `AnalysisLimits` | Os dez limites de recursos. `defaults()` traz os padrões, os métodos `with...` criam cópias alteradas e o construtor valida os valores |
| `AnalysisOptions` | Release Java alvo, se bibliotecas são analisadas e os limites |

### Artefato e inventário

| Arquivo | Representa |
|---|---|
| `ArtifactInfo` | Nome do arquivo, SHA-256, tamanho, layout, manifest e se é multi-release |
| `ArtifactLayout` | `CLASS_FILE`, `PLAIN_JAR` ou `SPRING_BOOT_JAR` |
| `ClassOrigin` | De onde a classe veio: aplicação, raiz do JAR Boot ou biblioteca |
| `ClassInfo` | Uma classe: nome, versão, modificadores, superclasse, interfaces, campos, métodos e tipos referenciados. `declares(nome, descriptor)` diz se ela declara um método; `withOrigin` cria cópia com outra origem |
| `FieldInfo` | Um campo: nome, descriptor, assinatura genérica, modificadores, anotações |
| `MethodInfo` | Um método: descriptor, exceções, anotações, se tem código, número de instruções e primeira linha |
| `AnnotationInfo` | Uma anotação: tipo, visibilidade e valores |
| `EnumConstant` | Valor de anotação que é constante de enum |
| `TypeName` | Valor de anotação que é um literal de classe |
| `Snapshots` | Auxiliar interno do pacote: copia os mapas de valores de `AnnotationInfo` e `Finding`, incluindo listas e mapas aninhados |

### Chamadas e grafo

| Arquivo | Representa |
|---|---|
| `MethodId` | Identidade de um método: entrada, classe, nome e descriptor. `display()` formata `classe#nome+descriptor` |
| `CallSite` | Uma instrução de invocação: quem chama, índice, linha, opcode e alvo simbólico |
| `Bootstrap` | Método de bootstrap de um `invokedynamic` e seus method handles |
| `CallKind` | Classificação da chamada: direta, virtual, de interface, dinâmica ou não resolvida |
| `Resolution` | Resultado da busca do alvo dentro do artefato |
| `CallEdge` | Um `CallSite` já classificado, com a entrada do alvo quando resolvido |
| `GraphNode`, `GraphEdge`, `CallGraph` | Nós, arestas e o grafo exportado em GraphML |
| `StringConstant` | Uma string retida para análise, com método, índice e linha |

### Achados e diagnósticos

| Arquivo | Representa |
|---|---|
| `Finding` | Um achado: id, tipo, status, sujeito, valor, evidências e limitações. Também define os nomes dos tipos |
| `Evidence` | De onde o achado veio: entrada, classe, método, descriptor, linha, índice e fonte |
| `EvidenceStatus` | `OBSERVED`, `INFERRED`, `VERIFIED` ou `UNKNOWN` |
| `Diagnostic` | Uma mensagem de diagnóstico com código, severidade, texto e entrada. `info`, `warning` e `error` são atalhos |
| `Severity` | `INFO`, `WARNING` ou `ERROR`. `ERROR` torna o resultado parcial |
| `Dependency` | Um indício de dependência com coordenadas, status, hash e tamanho |
| `ExternalPackage` | Um pacote referenciado e não definido no artefato |
| `AnalysisResult` | O resultado completo da análise, entregue aos exportadores |

---

## `archive/` — leitura do JAR

Lê o ZIP com limites e sem extrair nada para disco. Trata nomes de entrada como dados, nunca como caminhos.

### `ArchiveScanner`
Percorre o JAR uma vez. A classe interna `Scan` guarda o estado de uma varredura.

| Rotina | O que faz |
|---|---|
| `scan(...)` | Ponto de entrada: cria o estado, percorre e devolve o `ArchiveScan` |
| `topLevel(input)` | Laço principal sobre as entradas do arquivo externo; captura falhas de leitura e paradas por limite |
| `topLevelEntry(...)` | Trata uma entrada: duplicata, nome inseguro, classificação e despacho por papel |
| `deliverClass(...)` | Lê os bytes de uma classe dentro do limite e os entrega ao consumidor |
| `nestedJar(...)` | Lê uma biblioteca aninhada, calcula o hash e decide se abre |
| `scanNested(...)` | Percorre as entradas de uma biblioteca e confere a contagem declarada |
| `readManifest(...)` | Faz o parse do manifest e guarda os atributos principais |
| `readPom(...)` | Lê um `pom.properties` e extrai grupo, artefato e versão |
| `property(...)`, `truncate(...)` | Limpam e limitam o tamanho de valores de metadados |
| `account(bytes)` | Soma os bytes lidos e interrompe ao passar do total permitido |
| `countEntry()` | Conta entradas e interrompe ao passar do máximo |
| `checkDeadline()` | Interrompe quando o orçamento de tempo acaba |
| `result()` | Monta o `ArchiveScan` final |

`StopScan` é uma exceção interna usada para desfazer a pilha depois que um limite já foi registrado.

### Demais arquivos

| Arquivo | Responsabilidade |
|---|---|
| `BoundedReader` | Lê conteúdo de entradas contando cada byte. `read(in, max)` devolve os bytes ou `null` se passar do máximo; `drain(in)` consome o resto só para contar |
| `LayoutResolver` | `classify(nome)` decide o papel da entrada (manifest, pom, biblioteca, classe da raiz, da aplicação, versionada). `classPathWithinRoot` tira o prefixo `BOOT-INF/classes/` para comparar com o nome da classe |
| `EntryNames` | `unsafeReason(nome)` diz por que um nome é inseguro, ou `null`. `fileName(entrada)` devolve a parte depois da última barra |
| `ZipStructure` | Reconhece assinaturas ZIP e, em `declaredEntryCount`, localiza o registro de fim do diretório central e lê a contagem de entradas declarada |
| `ArchiveScan` | Resultado da varredura: layout, manifest, coordenadas, bibliotecas, duplicatas e contagens |
| `ClassEntry` | Os bytes de uma classe e de onde vieram, entregues ao consumidor |
| `NestedLibrary` | Uma biblioteca aninhada: entrada, tamanho, hash, se foi aberta e o que continha |
| `PomCoordinates` | Coordenadas lidas de um `pom.properties`. `complete()` exige as três partes |

---

## `bytecode/` — leitura de class files

Única pasta que usa o ASM.

### `ClassFileParser`
Converte os bytes de uma classe no modelo do domínio.

| Rotina | O que faz |
|---|---|
| `parse(...)` | Confere a assinatura, lê a versão, percorre a classe com o ASM e converte qualquer falha em `ClassParseException` |
| `dotted(nome)` | Troca `/` por `.` nos nomes internos |

Classes internas, uma por nível da estrutura:

| Classe | O que coleta |
|---|---|
| `ClassCollector` | Cabeçalho da classe, anotações, campos e os tipos referenciados. `addInternal`, `addDescriptor`, `addMethodDescriptor` e `addType` alimentam o conjunto de tipos; `result()` monta o `ParsedClass` |
| `MethodCollector` | Instruções de um método. Cada `visit...Insn` avança o índice de instrução; `visitMethodInsn` e `visitInvokeDynamicInsn` registram chamadas; `visitLdcInsn` retém strings aprovadas pelo predicado; `visitLineNumber` guarda a linha atual |
| `AnnotationCollector` | Valores de uma anotação ou de um array, de forma recursiva, com limite de 16 níveis. `convert` normaliza tipos, caracteres e arrays |

### Demais arquivos

| Arquivo | Responsabilidade |
|---|---|
| `Modifiers` | Traduz flags de acesso em nomes. `ofClass`, `ofField` e `ofMethod` existem porque o mesmo bit tem significados diferentes em cada contexto |
| `ParseBudget` | Teto de call sites e strings para toda a análise. `takeCallSite()` e `takeString()` consomem uma unidade; `exceeded()` informa se algo foi descartado |
| `ParsedClass` | Resultado do parse: inventário, chamadas e strings retidas |
| `ClassParseException` | Sinaliza que os bytes não são um class file legível |

---

## `analysis/` — análises sobre o modelo

Cada arquivo responde a uma pergunta sobre as classes já lidas.

| Arquivo | Pergunta que responde |
|---|---|
| `ClassIndex` | Esta classe está no artefato? `contains`, `ambiguous` e `unique`, que só devolve a classe quando há exatamente uma definição |
| `CallReferenceAnalyzer` | Que tipo de chamada é esta? `analyze` classifica e ordena todos os call sites; `classify` aplica a regra por opcode e pela presença do alvo, e consulta `TypeHierarchy` quando o dono não declara o método |
| `TypeHierarchy` | De qual supertipo do artefato o dono herda este método? Superclasses primeiro, depois interfaces; para sem resposta em superclasse externa, supertipo duplicado, interfaces sem relação entre si ou depois de 256 supertipos |
| `ArtifactComparator` | O que mudou entre duas análises? `compare` casa classes por nome, membros por nome e descriptor, endpoints e dependências por chave, e devolve um `ArtifactDiff` |
| `CallGraphBuilder` | Como fica o grafo? `build` cria um nó por método e uma aresta por chamada; `target` decide o nó de destino; `declared`, `put` e `shortHash` geram identificadores determinísticos |
| `EndpointAnalyzer` | Que mapeamentos REST estão declarados? Detalhado abaixo |
| `IndicatorAnalyzer` | Há sinais de acesso a dados? `analyze` percorre chamadas, strings e anotações; `callFinding`, `sqlFinding` e `annotationFindings` criam os achados |
| `SqlText` | Isto parece SQL, e como exportar sem vazar? `looksLikeSql`, `redact` e `truncated` |
| `DependencyAnalyzer` | Do que o artefato depende? `dependencies` lista bibliotecas, coordenadas embutidas e `Class-Path`; `externalPackages` agrupa por pacote os tipos externos; `nested` e `fromFileName` definem o status das coordenadas |
| `FileNameCoordinates` | Dá para tirar artefato e versão do nome do arquivo? `infer` só responde quando há uma única divisão possível |
| `FindingFactory` | Como criar um achado com id estável? `create` exige evidência e calcula o id; `canonical` gera o texto que entra no hash |

### `EndpointAnalyzer` em detalhe

| Rotina | O que faz |
|---|---|
| `analyze(...)` | Percorre as classes e, ao final, aponta rotas programáticas |
| `analyzeClass(...)` | Lê o mapeamento da classe, percorre os métodos e emite diagnósticos de casos não suportados |
| `emit(...)` | Combina caminhos e métodos HTTP de classe e método e cria um achado por par |
| `parse(annotation)` | Extrai caminhos, métodos HTTP, `consumes`, `produces`, `params` e `headers`; detecta conflito entre `value` e `path` |
| `combine(prefixo, sufixo)` | Junta dois caminhos com exatamente uma barra |
| `composed(...)` | Detecta anotação própria que é ela mesma um mapeamento |
| `reportInheritance(...)` | Avisa sobre mapeamentos em interface, classe abstrata ou supertipo |
| `reportProgrammaticRoutes(...)` | Avisa quando a classe usa `RouterFunctions` |
| `known`, `isMapping`, `strings`, `orEmpty`, `override`, `union` | Auxiliares de filtragem e combinação de listas |

---

## `export/` — formatos de saída

| Arquivo | Responsabilidade |
|---|---|
| `JsonExporter` | `export(result)` monta o JSON completo com ordem de campos fixa. Há um método por seção: `artifact`, `options`, `summary`, `classNode`, `callNode`, `dependencyNode`, `packageNode`, `findingNode`, `diagnosticNode`. `annotations` exporta só o tipo da anotação |
| `DiffExporter` | `json(diff)` e `markdown(diff)` escrevem a comparação de dois artefatos, com as mesmas regras de sanitização e o mesmo teto de 500 linhas por tabela |
| `MarkdownExporter` | `export(result)` gera o resumo legível, com um método por seção: `artifact`, `summary`, `endpoints`, `indicators`, `dependencies`, `classes`, `diagnostics`. `capped` e `note` limitam cada tabela a 500 linhas |
| `GraphMlExporter` | `export(graph)` escreve o grafo em GraphML com o escritor XML do JDK. `data` omite valores ausentes |
| `TextSanitizer` | Torna seguro o texto vindo do artefato. `wellFormed` corrige surrogates sem par; `visible` mostra caracteres de controle e de formatação como `\uXXXX`; `markdown` escapa HTML, formatação e links automáticos |

---

## `decompile/` — visão decompilada (opcional)

Único pacote que usa o Vineflower. O pipeline de análise não depende dele; as duas coisas são regras do
`ArchitectureTest`.

| Arquivo | O que faz |
|---|---|
| `SourceDecompiler` | Contrato: bytes de classe por nome interno entram, texto por nome de classe sai |
| `VineflowerDecompiler` | Adaptador do Vineflower, todo em memória: `MemorySource` entrega os bytes e recolhe o texto; `DiscardingSaver` e `SilentLogger` existem porque a biblioteca os exige |
| `DecompileService` | Roda uma classe por vez numa thread com prazo; erro, falta de texto e estouro de prazo viram diagnóstico; depois de um estouro nada mais é iniciado |
| `DecompiledClass` | Resultado de uma classe pedida; `source` nulo quando não deu |

Em `application/`, `ClassFileCollector` reúne os bytes da classe pedida e das aninhadas pelo mesmo `ArchiveScanner`
da análise.

---

## `infrastructure/` — utilitários técnicos

| Arquivo | Responsabilidade |
|---|---|
| `Hashing` | SHA-256 em hexadecimal de bytes, de texto ou de um arquivo lido em blocos |
| `Deadline` | Orçamento de tempo cooperativo. `startingNow(ms)` inicia; `expired()` informa se acabou |
| `DiagnosticLog` | Coletor de diagnósticos com teto. `info`, `warning` e `error` registram; `hasErrors()` define se o resultado é parcial; `sorted()` devolve a lista ordenada e avisa se algo foi descartado |
| `SafeFileWriter` | Gravação de relatórios. `requireWritable` verifica os destinos; `write` grava em arquivo temporário e move para o destino; `check` recusa link simbólico, diretório e arquivo existente sem `--overwrite` |
| `OutputRefusedException` | Sinaliza destino que não pode ser gravado. A CLI a converte em código 2 |
| `ToolInfo` | Nome da ferramenta e versão lida de `nexus.properties` |

---

## `src/test/java/` — testes

### `dev/nexus/` — classes de teste

| Arquivo | O que verifica |
|---|---|
| `InventoryTest` | Inventário de um JAR simples, `.class` isolado e classe sem informação de debug (T01, T02, T09) |
| `LayoutTest` | Layout Spring Boot e seleção multi-release (T03, T04) |
| `RobustnessTest` | Arquivos inválidos e truncados, nomes hostis, duplicatas, todos os limites e ausência de efeito colateral (T05, T06, T07, T13) |
| `CallReferenceTest` | Classificação das cinco formas de invocação e a montagem do grafo (T08) |
| `EndpointTest` | Combinação de mapeamentos, casos não suportados e artefato sem endpoints (T10, T11, T17) |
| `DependencyTest` | Coordenadas observadas, inferidas e desconhecidas (T12) |
| `ExportTest` | Texto hostil nos três formatos, determinismo e não vazamento de segredos (T14, T15, T18) |
| `CliTest` | Ajuda, versão, uso inválido, códigos de retorno e proteção de arquivos existentes (T16) |
| `ReviewRegressionTest` | Um teste para cada defeito encontrado na revisão independente |
| `ArchitectureTest` | Regras ArchUnit: dependências permitidas entre pacotes, ausência de ciclos e proibição de APIs que carregam ou executam código |
| `ImmutabilityTest` | Os 13 records com coleção copiam listas, mapas e arrays, inclusive os aninhados em mapas de valores; o resultado não muda depois de montado |
| `ArchiveUnitsTest` | Casos de borda das funções puras de `archive`: classificação de nomes, nomes inseguros, assinaturas ZIP e contagem do registro final |
| `MalformedInputTest` | Classes com cabeçalho quebrado ou versão futura, metadados ilegíveis, biblioteca aninhada hostil e valores de anotação |
| `ByteAccountingTest` | Cada tipo de entrada pulada (insegura, duplicada, módulo, outra, grande demais, dentro de biblioteca) conta no limite de bytes; duplicatas, arquivos aninhados e falha de leitura saem com o diagnóstico certo |
| `HostileInputFuzzTest` | Alvos de fuzzing do Jazzer: parser de classe, analisador de arquivo e scanner de ZIP lido da memória; no build normal só reexecutam as sementes |
| `analysis/AnalysisUnitsTest` | Os analisadores chamados direto sobre objetos do modelo montados à mão: diagnósticos de endpoint, identidade dos achados, anotações transacionais e de query, chamadas JPA, ordenação e classificação de referências, fronteiras do reconhecimento de SQL |
| `GoldenReportTest` | Um resultado montado à mão, exportado em JSON, Markdown e GraphML e comparado byte a byte com os arquivos de referência em `src/test/resources/dev/nexus/golden/` |
| `LimitsAndCliUnitsTest` | Validação dos limites e do Java alvo, o log de diagnósticos, o corte de achados, e o que os comandos imprimem e devolvem |
| `DeadlineTest` | O orçamento de tempo com relógio controlado pelo teste, inclusive a checagem entre as entradas de uma biblioteca |
| `ClassFileParserTest` | O parser chamado diretamente: famílias de instrução, anotação em campo, tetos de strings e chamadas, e classes montadas à mão (anotação aninhada demais, sem superclasse, descritor inválido) |
| `NexusJarIT` | Executa o JAR empacotado como subprocesso e confere saídas e códigos |

### `dev/nexus/testing/` — apoio aos testes

| Arquivo | Responsabilidade |
|---|---|
| `JarBuilder` | Monta JARs em memória. `manifest`, `add` e `fixtureClass` acrescentam entradas; `build` devolve os bytes |
| `Fixtures` | Fábrica de artefatos de teste. `classBytes` lê uma fixture compilada como bytes; `syntheticClass` e `weirdClass` geram classes com o ASM; `withoutDebugInfo` remove linhas; `simpleJar` e `bootJar` montam os JARs padrão; `replaceAscii` forja nomes duplicados; `analyze`, `classNamed`, `method`, `diagnostics` e `hasDiagnostic` encurtam as verificações |

### `fixtures/` — classes analisadas pelos testes

São o alvo da análise. Os testes leem seus bytes como recurso e nunca as carregam.

| Arquivo | Para que existe |
|---|---|
| `simple/Shape` | Interface, para testar modificadores e métodos sem código |
| `simple/Circle` | Campos com modificadores variados, métodos sobrecarregados, exceção declarada e método bridge |
| `simple/ShapeRegistry` | Campo genérico, método estático e lambda |
| `calls/BaseKinds` | Classe base com um método herdado |
| `calls/CallKinds` | Um método para cada forma de invocação, mais a chamada herdada: não resolvida quando a classe é analisada sozinha, `DECLARED_ON_SUPERTYPE` quando `BaseKinds` está no mesmo JAR |
| `web/OrderController` | Mapeamentos comuns: tipo e método, arrays, aliases, `ANY`, `consumes`, `produces`, `params`, `headers` |
| `web/RootController` | Mapeamento vazio e caminho com placeholder |
| `web/ConflictController` | Alias conflitante e uso de anotação composta |
| `web/AuditedGet` | Anotação composta sem `@AliasFor`: é resolvida |
| `web/AliasedGet` | Anotação composta com `@AliasFor`: o atributo `route` sobrescreve o caminho |
| `web/VersionOne` | Anotação composta de tipo, que fixa um prefixo de caminho |
| `web/ComposedController` | Usa as três anotações compostas |
| `web/ContractApi` | Mapeamento declarado em interface |
| `data/OrderRepository` | JDBC, `@Transactional`, SQL e strings com segredos falsos |
| `hazard/SideEffect` | Inicializador estático que gravaria um arquivo se a classe fosse carregada |

---

## Onde mexer para cada tipo de mudança

| Quero... | Arquivo |
|---|---|
| Acrescentar um comando ou opção | `cli/` |
| Mudar um limite padrão | `domain/AnalysisLimits` |
| Reconhecer um novo layout de archive | `archive/LayoutResolver` e `ArchiveScanner` |
| Ler mais um atributo do class file | `bytecode/ClassFileParser` e o record correspondente em `domain/` |
| Suportar outra anotação de mapeamento | `analysis/EndpointAnalyzer` |
| Detectar outro indicador de acesso a dados | `analysis/IndicatorAnalyzer` |
| Ajustar o que é redigido em SQL | `analysis/SqlText` |
| Acrescentar um campo ao JSON | `export/JsonExporter`, avaliando subir o `schemaVersion` |
| Criar um novo formato de saída | novo exportador em `export/` e um comando em `cli/` |
| Mudar a ordem ou a composição do pipeline | `application/ArtifactAnalyzer` |

Toda mudança de comportamento precisa de um teste em `src/test/java/dev/nexus/`.
