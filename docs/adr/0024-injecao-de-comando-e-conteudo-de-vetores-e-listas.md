# 0024. Injeção de comando e conteúdo de vetores e listas

Data: 30/11/2026. Estado: aceita; medição em `docs/AVALIACAO_COMANDO.md`. Segue os ADR 0022 e 0023.

## Contexto

O motor de fluxo já tem famílias de destino (ADR 0022). Injeção de comando (CWE-78) tem a mesma forma: um valor de fora chega
ao comando de `Runtime.exec` ou `ProcessBuilder`. Há uma diferença que o SQL e o caminho não tinham: no Benchmark só uma
parte dos casos passa o comando como `String` (`exec(cmd + bar)`). A maioria passa um vetor (`exec(args)`, `exec(cmd, argsEnv)`
com `argsEnv = {bar}`) ou uma lista (`new ProcessBuilder(argList)` depois de `argList.add(...)`). O motor segue o valor de um
elemento lido de um vetor (`AALOAD`), mas não o que foi guardado nele (`AASTORE`) nem o que entrou numa lista (`add`).

## Decisão (primeiro corte)

**Família `COMMAND`**, achado `COMMAND_INJECTION_CANDIDATE` (`INFERRED`), com os mesmos limites escritos no achado:
validação entre a entrada e o comando (lista permitida, escape) não é avaliada.

| Destino | Argumentos que contam |
|---|---|
| `java.lang.Runtime.exec` (todas as sobrecargas) | todo argumento `String`, `String[]` ou `List`, o ambiente (`envp`) inclusive; o `File` do diretório não |
| `java.lang.ProcessBuilder.<init>` e `ProcessBuilder.command` | todo argumento `String`, `String[]` ou `List` |

**Conteúdo de vetores e listas, só no contêiner que é o argumento do destino.** Um vetor criado no método (`ANEWARRAY` de `String`) tem como origem a origem de todo valor
guardado nele (`AASTORE`) no mesmo método; uma lista criada no método (`ArrayList`, `LinkedList`) tem como origem a de todo
`add` feito nela. O contêiner é reconhecido por onde foi criado, seguindo cópias e variáveis locais, como `createdHere` do
`SecurityScanner`. É flow-insensitive: um elemento guardado depois da chamada também conta. Vale para todo destino cujo argumento seja vetor ou lista: hoje o comando e
`Paths.get(base, String...)`, que o ADR 0022 deixou aberto. SQL e SSRF não têm argumento assim e não mudam.

## Fora de escopo

Contêineres vindos de parâmetro, de campo ou de chamada (o conteúdo não é conhecido), `addAll`, `Arrays.asList`, `List.of`,
`String.split` refeito em lista, e chamadas por `ScriptEngine`, `JNDI` e reflexão.

## Dados para medir (nenhum rótulo é meu)

| Conjunto | Origem | Casos |
|---|---|---|
| OWASP Benchmark 1.2 | gabarito oficial, categoria `cmdi` | 251 (126 reais) |
| Juliet Java 1.3 | CWE-78, por construção (`bad` e `good*`) | 724 arquivos |
| Código real | os três projetos já rotulados para caminho e SSRF, rotulados agora também para comando | a rotular |

A primeira leitura de cada conjunto vale como independente; o Benchmark foi usado para ver o desenho (a forma dos casos), então
ajustes depois dela o tornam conjunto de ajuste e ficam declarados.

## Critérios de aceite

| ID | Critério | Verificação |
|---|---|---|
| A01 | SQL, caminho e SSRF inalterados nos conjuntos rotulados, salvo ganhos declarados pelo conteúdo de vetores | rodadas antes e depois (`measure-all.sh`) |
| A02 | Cada destino acusa o padrão em bytecode gerado (`String`, vetor, lista, ambiente) e não acusa a variante constante | testes com bytecode gerado |
| A03 | Valor guardado em vetor ou lista por um auxiliar do artefato é achado no chamador (`viaHelper`) | teste |
| A04 | Medição no Benchmark (`cmdi`) e no Juliet (CWE-78) publicada com acerto, falso positivo e ajustes | `docs/AVALIACAO_COMANDO.md` |
| A05 | Medição em código real, rotulada às cegas, publicada com os limites do rotulador | idem |
| A06 | Esteira: revisão independente de leitura, PIT e gate | execução |

## Resultado (30/11/2026)

A primeira versão aplicava o conteúdo a qualquer contêiner e fez os falsos positivos do Benchmark voltarem (SQL 0,0% para 14,2%, caminho 0,0% para 14,8%): os casos seguros
guardam um valor numa lista e o removem, e a ordem das escritas não é conhecida. O modelo passou a valer só quando o contêiner é ele próprio o argumento do destino; a leitura
de um elemento (`list.get`, `array[i]`, `map.get`) toma a origem do contêiner como antes. A01 cumprido: SQL e caminho idênticos aos do ADR 0023 em todos os conjuntos.
A04: Benchmark `cmdi` 61,1% de acerto e 0,0% de falso positivo (conjunto de ajuste, porque foi ele que mostrou o problema); Juliet CWE-78 74,5% e 2,7%. A05: código real, 9 de 10
inícios de processo e 1 falso positivo em 3 seguros, com 15 ocorrências rotuladas. A06: revisão independente sem defeito de lógica; um teste fraco e um defeito raro (marcador de parâmetro no índice 0)
corrigidos com teste.
