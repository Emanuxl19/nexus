# Avaliação do achado de injeção de comando

Objetivo: medir o que `COMMAND_INJECTION_CANDIDATE` (ADR 0024) acerta e erra. O achado usa o mesmo motor de fluxo do SQL,
do caminho e do SSRF, com `Runtime.exec` e `ProcessBuilder` como destinos e o conteúdo de vetores e listas como novidade.

## Como reproduzir

1. Benchmark: `nexus analyze bm-classes.jar --out saida --format json` e
   `python scripts/owasp_benchmark_eval.py expectedresults-1.2.csv saida/nexus-report.json cmdi`.
2. Juliet CWE-78 (732 fontes, compilados com `-proc:none`): `python scripts/security_eval.py saida/nexus-report.json`.
3. Código real (Security Shepherd, WebGoat atual, `java-sec-code`): um agente que só leu o fonte, sem ver o NEXUS, listou
   cada início de processo e rotulou `VULN`, `SAFE` ou `UNCLEAR`; `python scripts/security_real_eval.py rotulos.tsv saida/nexus-report.json`.

## Resultado

| Conjunto | Acerto | Falso positivo |
|---|---|---|
| OWASP Benchmark `cmdi` (251 casos) | 77 de 126 (61,1%) | 0 de 125 (0,0%) |
| Juliet CWE-78 (444 famílias) | 331 de 444 (74,5%) | 12 de 444 (2,7%) |
| Código real (3 projetos, 15 ocorrências rotuladas) | 9 de 10 inícios de processo | 1 de 3 seguros |

**O Benchmark `cmdi` é conjunto de ajuste.** Na primeira leitura, com o conteúdo de vetores e listas aplicado a qualquer contêiner,
o Benchmark deu acerto de 75,4% e falso positivo de 16,0% (0,594), e o SQL e o caminho do mesmo conjunto voltaram a ter falsos positivos
(SQL de 0,0% para 14,2%, caminho de 0,0% para 14,8%). Os casos seguros do Benchmark guardam um valor numa lista, removem ou
substituem, e a ordem das escritas não é conhecida: a lista inteira passava a contar como contaminada. A correção, feita depois de
ver isso, restringe o modelo ao contêiner que é ele próprio o argumento do destino (`exec(String[])`, `new ProcessBuilder(List)`);
a leitura de um elemento (`list.get`, `array[i]`, `map.get`) continua a tomar a origem do contêiner como antes. Depois dela
SQL e caminho voltaram aos números do ADR 0023 e o `cmdi` ficou no resultado acima.

Os 12 falsos positivos do Juliet são a família `_81` (classe abstrata sobrescrita), a mesma dos outros tipos.

## Código real, por conjunto

| Projeto | Rótulos | Achados do NEXUS | Resultado |
|---|---|---|---|
| Security Shepherd | nenhum início de processo no fonte | 0 | sem falso positivo |
| WebGoat atual | 3 vulneráveis, 1 seguro | 2 | 2 de 3; o seguro (`executeDirect`, só constantes) não foi achado |
| `java-sec-code` | 7 vulneráveis diretos, 2 seguros, 2 executores de script | 7 | 7 de 7 diretos; 1 falso positivo |

- **Perdido no WebGoat:** `Runtime.exec(taskAction)` dentro de `readObject`, cujo valor vem de um campo desserializado; o motor não
  segue campo de objeto desserializado.
- **Falso positivo do `java-sec-code`:** `codeInjectSec` passa o valor por um filtro de lista permitida (`^[a-zA-Z0-9_/.-]+$`)
  antes do `sh -c`; o motor não avalia validação, como o achado diz.
- **Fora do corte:** `Rce.jsEngine` e `Rce.groovyshell` avaliam texto da requisição como script; não iniciam processo direto e
  não estão entre os destinos. O rotulador os marcou como vulneráveis e disse que podiam ser excluídos; ficam fora da conta.

## Revisão independente

Um revisor que só leu o código não achou defeito que mude SQL, caminho ou SSRF nem que faça o modelo de conteúdo vazar para a
leitura de elementos. Dois testes foram corrigidos (o teste de leitura de elemento não exercitava o modelo; agora usa um destino
de vetor cujo elemento vem de `list.get` ou de `array[i]`) e um defeito raro foi corrigido com teste: o marcador de parâmetro
colidia com o índice 0 em `creationsOf`, o que podia esconder uma lista criada na primeira instrução do método.

## Listas e mapas com estado conhecido (ADR 0027, 01/12/2026)

Benchmark `cmdi` (conjunto de ajuste): acerto de 61,1% (77 de 126) para 86,5% (109 de 126), falso positivo mantido em 0,0%; pontuação de 0,611 para 0,865. Código real inalterado. **Ressalva:** estes números são da versão anterior às duas correções da revisão independente (lambda que captura o contêiner e embaralhamento de pilha). Essas correções só deixam o modelo mais conservador, mas a medição completa depois delas **não foi repetida**: o sistema encerrou o processo por falta de memória. Está pendente.

## Limites

- Um leitor, uma leitura por conjunto; 15 ocorrências em código real: a faixa de confiança é muito larga.
- Contêineres que vêm de parâmetro, campo ou chamada (inclusive `Arrays.asList`, `List.of`, `addAll`, `toArray`) não têm conteúdo
  conhecido; o parâmetro `List` é fonte de parâmetro.
- O ambiente (`envp`) de `Runtime.exec` conta como destino, como o Benchmark rotula.
- Escape, aspas e lista permitida entre a entrada e o comando não são avaliados.
- O motor ignora a ordem das escritas dentro do vetor ou da lista que é o destino: um valor guardado depois da chamada também conta.
