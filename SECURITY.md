# Segurança do NEXUS

O NEXUS lê arquivos que podem ter sido montados para atacar quem os analisa. Este documento diz o que ele garante
diante de um arquivo hostil, o que não garante e como cada garantia é verificada.

Versão coberta: 0.1.0.

## O que se assume

- O arquivo analisado é dado não confiável: nomes de entrada, manifest, `pom.properties`, bytes de classe, strings e
  valores de anotação podem ter qualquer conteúdo.
- Quem roda o NEXUS é confiável: escolhe o arquivo, os limites e o diretório de saída.
- O atacante quer um destes resultados: executar código na máquina de quem analisa, gravar fora do diretório de
  saída, esgotar CPU, memória ou disco, esconder uma classe do relatório, ou fazer o relatório carregar conteúdo
  ativo ou um segredo.

## Garantias

| Garantia | Como é sustentada | Onde é verificada |
|---|---|---|
| Nenhuma classe analisada é carregada, definida ou inicializada | O bytecode é lido com o `ClassReader` do ASM, que só interpreta bytes | `ArchitectureTest` proíbe `ClassLoader`, `Class.forName`, `ObjectInputStream`, `ProcessBuilder`, `Runtime`, `java.net` e reflexão no código de produção; `RobustnessTest.t13` confere que um inicializador estático da classe analisada não roda |
| Nada do arquivo é extraído para disco | Nomes de entrada são só comparados e reportados; os únicos arquivos gravados são os relatórios | `RobustnessTest.t06` |
| Nomes de entrada perigosos são ignorados | `..`, caminho absoluto, barra invertida, letra de unidade e caractere de controle geram `UNSAFE_ENTRY_NAME` | `ArchiveUnitsTest`, `MalformedInputTest`, alvo de fuzzing `archiveStream` |
| O consumo de recursos tem teto | Limites de tamanho de entrada, entradas por arquivo, bytes por entrada, bytes por biblioteca, bytes descompactados acumulados, profundidade e tempo | `RobustnessTest.t07`, `ByteAccountingTest` |
| Os limites valem para os bytes realmente lidos | Todo conteúdo passa por um contador, inclusive o de entradas que são puladas; os tamanhos declarados no ZIP não são usados | `ByteAccountingTest` |
| Nenhum corte é silencioso | Todo limite atingido, leitura interrompida ou entrada ignorada gera diagnóstico, e erros marcam o resultado como parcial (código de saída 3) | `MalformedInputTest`, `RobustnessTest` |
| Uma classe malformada não derruba a análise | O parser converte qualquer falha do ASM em `CLASS_PARSE_FAILED` para aquela entrada | `ClassFileParserTest`, alvo de fuzzing `classBytes` |
| Entrada ou classe duplicada não é resolvida ao acaso | `DUPLICATE_ENTRY` e `DUPLICATE_CLASS`; nenhuma das cópias é usada | `RobustnessTest.t06`, `ByteAccountingTest` |
| Divergência entre as entradas lidas e o diretório central é sinalizada | `ARCHIVE_ENTRY_COUNT_MISMATCH`, `ARCHIVE_ENTRY_COUNT_UNVERIFIED`, `ARCHIVE_TRUNCATED`, `NESTED_ARCHIVE_INCONSISTENT` | `ReviewRegressionTest`, `MalformedInputTest` |
| Texto do arquivo não vira conteúdo ativo no relatório | Escape em Markdown e GraphML; nenhum HTML ativo | `ExportTest` |
| Segredos em SQL são redigidos | Literais entre aspas, literais numéricos e atribuições como `password=...` são mascarados; texto limitado a 240 caracteres; valores de anotação e demais strings não são exportados | `ExportTest`, `ReviewRegressionTest` |
| Relatório existente não é sobrescrito sem pedido | Exige `--overwrite`; link simbólico no destino é sempre recusado | `CliTest` |

Limites padrão: entrada de 256 MiB, 25.000 entradas por arquivo (cada biblioteca aninhada conta à parte), 16 MiB por
classe, 64 MiB por biblioteca aninhada, 512 MiB descompactados acumulados, profundidade de aninhamento 1 e 60
segundos. Todos são configuráveis na linha de comando.

## O que não é garantido

- **O orçamento de tempo é cooperativo.** Ele é checado entre entradas, não dentro da descompactação de uma entrada.
  Não substitui um sandbox nem um limite de processo.
- **A soma de entradas entre arquivos não tem teto próprio.** O limite de entradas vale por arquivo. O total fica
  contido pelos limites de bytes e de tempo.
- **Classe escondida com a contagem certa passa.** Só o número de entradas é comparado com o diretório central. Um
  arquivo com uma entrada isca no fluxo e a classe real só no diretório central, com o mesmo total, não é detectado.
- **ZIP64 não é lido.** Um arquivo que usa o registro ZIP64 sai sempre como parcial, com
  `ARCHIVE_ENTRY_COUNT_UNVERIFIED`.
- **O hash e a varredura leem o arquivo em momentos diferentes.** Se o arquivo mudar entre as duas leituras, o
  SHA-256 do relatório pode não corresponder ao que foi analisado.
- **A redação de segredos é por padrão de texto.** Cobre literais e atribuições reconhecidas dentro de SQL. Um segredo
  em formato que os padrões não reconhecem, dentro de uma string com aparência de SQL, pode aparecer no relatório.
- **Limites altos demais voltam o risco para quem configurou.** Um limite de biblioteca aninhada acima de 2 GiB, por
  exemplo, termina em falta de memória em vez de diagnóstico.
- **WAR, AAR, JMOD e descritores de módulo não são layouts suportados.**

Para analisar arquivos de origem desconhecida, rode o NEXUS com um usuário sem privilégios e, se possível, dentro de
um contêiner com limite de memória e de tempo.

## Como o projeto é verificado

| Verificação | Frequência |
|---|---|
| Testes, regras de arquitetura, cobertura mínima, SpotBugs com FindSecBugs, formatação | Todo `mvn verify` e todo push (job `quality-gate`, em Linux e Windows) |
| Gitleaks no histórico e OSV-Scanner nas dependências | Todo push (job `security-scan`) e `scripts/security-scan.ps1` |
| Mutation testing (PIT) no projeto inteiro | Sob demanda, perfil `mutation` |
| Fuzzing (Jazzer) com mutação | Sob demanda, `scripts/fuzz.ps1`; recomendado antes de cada versão |

Números medidos, defeitos já encontrados por cada técnica e pendências estão em `docs/QUALITY_GATE.md`.

## Como relatar uma vulnerabilidade

O repositório é privado, então o relato vai direto ao mantenedor, por issue no próprio repositório ou por contato
pessoal. Inclua a versão, o comando executado, o que era esperado e, se puder, o arquivo que reproduz o problema.
Se o repositório for aberto, o relato privado de vulnerabilidade do GitHub precisa ser habilitado antes, e este
trecho atualizado para não pedir detalhes de exploração em issue pública.

Um arquivo que faz o NEXUS lançar exceção não tratada, estourar um limite sem diagnóstico, omitir uma classe sem
marcar o resultado como parcial ou gravar fora do diretório de saída é tratado como vulnerabilidade.
