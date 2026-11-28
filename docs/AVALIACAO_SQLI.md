# Avaliação da detecção de SQL Injection no OWASP Benchmark

Objetivo: medir, com um conjunto rotulado, o que o achado `SQL_INJECTION_CANDIDATE` acerta e erra. Os números abaixo
vêm de execuções reais e são o ponto de partida, não uma promessa.

## Como reproduzir

1. Clonar o OWASP BenchmarkJava **fora deste repositório** (licença GPL-2.0; é só dado de teste) e compilar sem
   executar nada: `git clone https://github.com/OWASP-Benchmark/BenchmarkJava.git benchmark`, depois
   `mvn -B -ntp compile`. Commit usado: `10dfcc54ad02dcfcb358b0ba4a0fef8c919a6d17`.
2. Empacotar `target/classes` num JAR (`jar cf bm-classes.jar org`).
3. `nexus analyze bm-classes.jar --out saida --format json`.
4. `uv run --no-project python -I scripts/owasp_benchmark_eval.py benchmark/expectedresults-1.2.csv saida/nexus-report.json sqli`.

Categoria `sqli`: 504 casos (272 vulneráveis, 232 não vulneráveis), conferidos no `expectedresults-1.2.csv`.
Um caso conta como sinalizado quando há um `SQL_INJECTION_CANDIDATE` na classe do teste.
Pontuação = taxa de verdadeiros positivos − taxa de falsos positivos (definição do próprio Benchmark).

## Resultados (28/11/2026)

| Versão do analisador | TP | FN | FP | TN | TPR | FPR | Pontuação |
|---|---|---|---|---|---|---|---|
| Só dentro do método (ADR 0012) | 9 | 263 | 3 | 229 | 3,3% | 1,3% | 0,020 |
| + `URLDecoder.decode` e `Cookie.getValue` | 21 | 251 | 8 | 224 | 7,7% | 3,4% | 0,043 |
| + resumos de retorno entre métodos (ADR 0013) | 81 | 191 | 42 | 190 | 29,8% | 18,1% | 0,117 |
| + `Map.get`, `Enumeration`, índice de array, `getHeaders` | 111 | 161 | 62 | 170 | 40,8% | 26,7% | 0,141 |
| + poda de ramos por constantes inteiras (ADR 0014) | 111 | 161 | 14 | 218 | 40,8% | 6,0% | 0,348 |
| + `getParameterMap`/`getParameterValues` no tipo `HttpServletRequest` | 145 | 127 | 25 | 207 | 53,3% | 10,8% | 0,425 |

Tempo da análise do JAR do Benchmark (4.541 classes, 111.696 referências de chamada): de 4 a 9 s.

## O que explica os erros

- **Falsos positivos que restam (25):** conforme o caso, condições que dependem de valores que o analisador não
  avalia (strings, `charAt`, listas e mapas com elementos adicionados e removidos). A poda só avalia inteiros
  constantes (ADR 0014).
- **Falsos negativos que restam:** fluxo por mais de um nível de método auxiliar (o resumo é de um nível),
  chamadas virtuais resolvidas só pelo dono simbólico, e sumidouros dentro de classes auxiliares do próprio projeto.

## Limites desta medição

- Um único conjunto, escrito para testar ferramentas: não representa aplicações reais. O próprio OWASP avisa isso.
- Não há comparação com outras ferramentas rodadas por nós; não citamos números públicos de terceiros.
- **Risco de ajuste ao teste:** as últimas correções (fontes de `HttpServletRequest`, contêineres, poda) foram
  motivadas pelos erros deste mesmo conjunto. Os números acima, portanto, tendem a ser otimistas para código
  real. Um conjunto independente (outro projeto rotulado, ou código real revisado à mão) ainda falta.
