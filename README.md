# NEXUS

CLI e biblioteca Java para **análise estática de JARs e arquivos `.class` autorizados, sem executar o artefato**.
A partir do bytecode e dos metadados do archive, o NEXUS reconstrói inventário de classes, referências de chamadas,
mapeamentos REST declarados com Spring, indicações de dependências e indicadores técnicos de acesso a dados, e
exporta tudo em JSON, Markdown e GraphML com evidência rastreável.

O resultado determinístico é a fonte de verdade. Não há LLM, decompilador, rede, banco ou serviço externo no
caminho da análise.

Use apenas com artefatos próprios, open source ou cuja análise esteja autorizada.

## Requisitos

- JDK 21 ou superior (o build recusa versões anteriores).
- Maven 3.9+ ou o Maven Wrapper incluído (`mvnw`, `mvnw.cmd`), que baixa o Maven 3.9.12 na primeira execução.

O formato da classe analisada é independente do JDK que executa o NEXUS: classes de qualquer versão suportada pelo
ASM 9.11.1 são lidas; versões não reconhecidas viram diagnóstico.

## Build

PowerShell (Windows):

```powershell
$env:JAVA_HOME = "C:\caminho\para\jdk-21"
.\mvnw.cmd clean verify
```

Linux/macOS:

```bash
export JAVA_HOME=/caminho/para/jdk-21
./mvnw clean verify
```

O build compila as fixtures próprias, roda os testes unitários, empacota o JAR executável
`target/nexus-0.2.0.jar` e executa os testes de integração contra esse JAR.

## Uso

```text
nexus analyze <file> --out <dir> [--format json|markdown|all] [--overwrite]
nexus inspect <file> --classes | --endpoints | --dependencies | --calls
nexus graph   <file> [--format graphml] --out <file> [--overwrite]
nexus report  <file> [--format markdown|json] --out <file> [--overwrite]
nexus diff    <old-file> <new-file> [--format markdown|json] --out <file> [--overwrite]
nexus decompile <file> --class <name> [--class <name>...] --out <dir> [--overwrite]
nexus --help | --version
```

`decompile` grava uma reconstrução em Java das classes pedidas, um arquivo por classe de primeiro nível, feita
pelo Vineflower. Não é o código-fonte original e **não é redigida**: todas as strings da classe aparecem no
texto. A classe é lida como dado e nunca é carregada nem executada. Detalhes e riscos em `SECURITY.md`.

`diff` analisa os dois artefatos e reporta classes, membros, endpoints declarados e dependências que foram
adicionados, removidos ou alterados. Corpos de método são comparados só pela contagem de instruções. O código de
retorno não indica se houve diferença (0 com as duas análises completas, 3 se alguma foi parcial); o campo
`identical` do JSON indica.

Opções comuns aos seis comandos: `--target-java <release>` (padrão 21), `--include-libs` e os limites
`--max-input-bytes`, `--max-entries`, `--max-entry-bytes`, `--max-nested-jar-bytes`, `--max-total-bytes`,
`--max-nested-depth`, `--time-budget-seconds`.

No Windows, o atalho `nexus.cmd` na raiz do projeto encontra o Java 21 sozinho e dispensa o `java -jar`:

```powershell
.\nexus.cmd analyze app.jar --out relatorios --include-libs
```

PowerShell:

```powershell
java -jar target\nexus-0.2.0.jar analyze app.jar --out relatorios --include-libs
java -jar target\nexus-0.2.0.jar inspect app.jar --endpoints
java -jar target\nexus-0.2.0.jar graph app.jar --format graphml --out relatorios\chamadas.graphml
java -jar target\nexus-0.2.0.jar report app.jar --format markdown --out relatorios\resumo.md
```

Linux/macOS:

```bash
java -jar target/nexus-0.2.0.jar analyze app.jar --out relatorios --include-libs
java -jar target/nexus-0.2.0.jar inspect app.jar --endpoints
```

`analyze` grava `nexus-report.json`, `nexus-report.md` e, com `--format all` (padrão),
`nexus-callgraph.graphml` no diretório indicado. Cada comando refaz a análise; não há cache.

### Saída e códigos de retorno

O resultado pedido vai para STDOUT e os diagnósticos para STDERR, ambos em UTF-8 e sem cores.
`inspect` imprime linhas separadas por tabulação.

| Código | Significado |
|---|---|
| 0 | Análise completa |
| 1 | Erro inesperado |
| 2 | Uso inválido, incluindo saída já existente sem `--overwrite` ou destino que não é arquivo regular |
| 3 | Resultado parcial: algo não pôde ser inspecionado (os relatórios são gravados e marcam `partial`) |
| 4 | Entrada rejeitada: inexistente, ilegível, formato não reconhecido ou acima do limite de tamanho |

Um relatório existente nunca é substituído sem `--overwrite`, e um link simbólico no destino é sempre recusado.

## O que é analisado

- **Entrada**: `.class` isolado, JAR padrão e JAR executável Spring Boot (`BOOT-INF/classes`, `BOOT-INF/lib`).
  O formato é decidido pela assinatura do arquivo, não pela extensão.
- **Inventário**: classes, superclasse, interfaces, modificadores, campos, métodos (nome + descriptor),
  assinaturas genéricas, exceções declaradas, tipos de anotações e arquivo-fonte quando presente.
- **Multi-release**: com `Multi-Release: true` no manifest, vale por classe a maior versão `<= --target-java`
  (mínimo 9); sem o sinalizador, entradas em `META-INF/versions` nunca substituem a base.
- **Chamadas**: cada instrução de invocação vira uma referência com opcode, dono, nome, descriptor, índice da
  instrução e linha quando há tabela de linhas, classificada como `DIRECT_REFERENCE`, `VIRTUAL_REFERENCE`,
  `INTERFACE_REFERENCE`, `DYNAMIC_SITE` ou `UNRESOLVED`. Quando o dono não declara o método, a busca sobe pelos
  supertipos que estão no artefato e aponta a declaração herdada (`DECLARED_ON_SUPERTYPE`).
- **Endpoints declarados**: `@RequestMapping`, `@GetMapping`, `@PostMapping`, `@PutMapping`, `@DeleteMapping` e
  `@PatchMapping`, combinando tipo e método; `@RequestMapping` sem método vira `ANY`.
- **Dependências**: bibliotecas aninhadas (com SHA-256), `pom.properties`, `Class-Path` do manifest e pacotes
  externos referenciados. Coordenadas são `OBSERVED` quando declaradas, `INFERRED` quando deduzidas do nome do
  arquivo sem ambiguidade e `UNKNOWN` nos demais casos.
- **Indicadores técnicos**: chamadas JDBC/JPA, constantes que parecem SQL e anotações transacionais.

## Modelo de evidência

Todo achado traz `status` (`OBSERVED`, `INFERRED`, `VERIFIED`, `UNKNOWN`), o sujeito, o valor e a evidência:
entrada do archive, classe, método, descriptor, índice da instrução e linha. Campos indisponíveis ficam `null`,
nunca zero. A v0.1 não produz `VERIFIED`.

O `id` de um achado são os 32 primeiros dígitos hexadecimais de
`SHA-256(sha256DoArtefato LF tipo LF sujeito LF valorCanônico)`, com as chaves do valor em ordem alfabética.
Não depende da ordem de varredura. Os relatórios não contêm data, hora nem caminhos absolutos: duas execuções
sobre o mesmo arquivo e as mesmas opções geram bytes idênticos.

Um relatório real, gerado a partir da fixture do projeto, está em
[`docs/examples/demo-boot-app`](docs/examples/demo-boot-app).

## Segurança e limites

- O artefato é lido como bytes. Nenhuma classe-alvo é carregada, definida ou inicializada; não há
  `Class.forName`, `URLClassLoader`, reflexão sobre o alvo, desserialização Java nem subprocessos.
- Nada é extraído para disco. Nomes de entradas são apenas comparados e reportados; os únicos arquivos gravados
  são os relatórios, com nomes fixos ou escolhidos na linha de comando.
- Entradas com `..`, caminho absoluto, barra invertida, letra de unidade ou caracteres de controle são ignoradas
  com diagnóstico. Entradas ou classes duplicadas são diagnosticadas e nenhuma cópia é usada.
- Limites padrão (todos configuráveis): entrada de 256 MiB, 25.000 entradas por arquivo (cada biblioteca aninhada conta à parte), 16 MiB por classe, 64 MiB por
  biblioteca aninhada, 512 MiB descompactados acumulados, profundidade de aninhamento 1, 60 s de orçamento.
  Os tamanhos são medidos nos bytes realmente lidos, não nos metadados do ZIP.
- Texto vindo do artefato é escapado em Markdown e GraphML; os relatórios não contêm HTML ativo.
- Valores de anotações e literais de string não são exportados. Só constantes com aparência de SQL entram no
  relatório, com literais entre aspas, literais numéricos e atribuições do tipo `password=...` redigidos e texto
  limitado a 240 caracteres.

Esses controles reduzem riscos conhecidos; não são uma garantia de segurança absoluta.

## Limitações

- O NEXUS **não executa** o artefato e portanto não observa comportamento em tempo de execução.
- **Não recupera o código-fonte original** e não decompila.
- **Não resolve despacho dinâmico**: reflexão, injeção de dependência, proxies, alvos de `invokedynamic` e a
  sobrescritas em subtipos não são seguidos. Uma aresta é uma referência simbólica, não prova de execução, e o
  grafo não é completo. A hierarquia só é usada para achar a declaração que o dono herda, e só dentro do
  artefato: se uma superclasse está fora dele, o método herdado continua `UNRESOLVED`.
- Endpoints são **mapeamentos declarados**, não rotas expostas: context path, placeholders (`${...}`), herança
  de mapeamentos e rotas programáticas (`RouterFunctions`) geram diagnóstico e não são resolvidos. Caminhos são
  reportados como declarados, sem barra inicial acrescentada.
- Anotação composta (uma anotação do próprio artefato que carrega um mapeamento do Spring) é resolvida, e o
  endpoint sai com status `INFERRED`. Atributos com `@AliasFor` explícito para o mapeamento carregado são
  aplicados, com o valor do uso ou o padrão do atributo. Outras formas (alias entre atributos da própria anotação,
  sobrescrita por nome sem `@AliasFor`, mais de um nível de composição) geram diagnóstico e nenhum endpoint.
- Indicadores de SQL/JDBC/JPA são heurísticos e não confirmam consulta executada nem regra de negócio. SQL montado
  por concatenação dinâmica não é detectado.
- Entradas são lidas pelos cabeçalhos locais do ZIP; do diretório central só a contagem de entradas é conferida, e
  archives ZIP64 ficam sem essa conferência. JARs com script de inicialização prefixado são rejeitados.
- O hash e a varredura leem o arquivo separadamente; não altere o arquivo durante a análise.
- WAR, AAR, JMOD e `module-info.class` não são suportados. Em bibliotecas aninhadas não há seleção multi-release.
- O orçamento de tempo é cooperativo: é verificado entre entradas e não interrompe um parser em andamento.
- Nenhuma CVE é atribuída a dependências.

## Estrutura

```text
src/main/java/dev/nexus/
  cli/             picocli, saída e códigos de retorno
  application/     ArtifactAnalyzer: orquestra o pipeline
  domain/          records imutáveis (sem ASM, Jackson ou picocli)
  archive/         leitura limitada do ZIP, layout e nomes de entrada
  bytecode/        visitors ASM e mapeamento para o domínio
  analysis/        chamadas, endpoints, dependências, indicadores, grafo
  export/          JSON, Markdown, GraphML e sanitização de texto
  infrastructure/  hash, limites de tempo, diagnósticos, escrita segura
  decompile/       único pacote que usa o Vineflower; prazo e contenção de falhas
src/test/java/
  dev/nexus/       testes T01–T18 e teste de integração do JAR
  fixtures/        classes-alvo próprias, lidas como bytes pelos testes
```

Decisões de arquitetura em [`docs/02_ARQUITETURA.md`](docs/02_ARQUITETURA.md); estado, evidências de execução e
pendências em [`docs/IMPLEMENTATION_STATUS.md`](docs/IMPLEMENTATION_STATUS.md). Gates de qualidade
(cobertura, SpotBugs, ArchUnit, formatação) e como rodá-los em [`docs/QUALITY_GATE.md`](docs/QUALITY_GATE.md).
O que o NEXUS garante diante de um arquivo hostil em [`SECURITY.md`](SECURITY.md); que técnica de teste responde a
que pergunta em [`docs/TESTING_STRATEGY.md`](docs/TESTING_STRATEGY.md); decisões registradas em
[`docs/adr`](docs/adr/README.md).

O código, as mensagens da CLI e o conteúdo dos relatórios estão em inglês; a documentação, em português.

As mudanças de cada versão estão em [`CHANGELOG.md`](CHANGELOG.md).

## Dependências

| Biblioteca | Versão | Licença | Uso |
|---|---|---|---|
| ASM (`org.ow2.asm:asm`) | 9.11.1 | BSD-3-Clause | leitura de class files |
| picocli | 4.7.7 | Apache-2.0 | CLI |
| Jackson Databind (+ core, annotations) | 2.23.0 | Apache-2.0 | JSON |
| Vineflower (`org.vineflower:vineflower`, artefato `slim`) | 1.12.0 | Apache-2.0 | só o comando `decompile` |
| JUnit Jupiter | 6.1.3 | EPL-2.0 | testes |
| Spring Web / Spring TX | 7.0.11 | Apache-2.0 | apenas anotações nas fixtures de teste |

O JAR executável empacota ASM, picocli, Jackson e Vineflower (cerca de 4,3 MB).
