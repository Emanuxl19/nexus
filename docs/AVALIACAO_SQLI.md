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

## Segundo conjunto, independente: Juliet Test Suite for Java (CWE-89)

Para reduzir o risco de ajuste ao Benchmark, o analisador foi rodado, **sem nenhum ajuste posterior**, no Juliet Test Suite for Java v1.3 (NIST SARD, domínio público), apenas a pasta `CWE89_SQL_Injection`: 3.668 fontes, 3.738 classes compiladas com `javac --release 8` e nunca executadas. Unidade de contagem: a família de um caso (`..._54a` a `..._54e` formam uma família); positivo quando há achado em método `bad*` ou classe `_bad`, negativo quando há achado em `good*` ou classe `_goodN`. Script: `scripts/juliet_eval.py`. Análise do JAR em cerca de 25 s.

| Conjunto | Casos | Acerto | Falso positivo | Pontuação |
|---|---|---|---|---|
| OWASP Benchmark (usado para ajustar) | 504 | 53,3% | 10,8% | 0,425 |
| Juliet CWE-89 (independente) | 2.220 famílias | 46,8% | 19,5% | 0,274 |

A queda de 0,425 para 0,274 confirma que os números do Benchmark eram otimistas. O que o Juliet mostra, por fonte de dados (185 famílias cada):

- Fontes que o NEXUS reconhece (`BufferedReader.readLine` em arquivo, socket, console e URL; `Cookie.getValue`; `getParameter`): 120 de 185 casos (64,9%) em todas elas. Os 65 restantes são variantes estruturais: fluxo por campos da classe, cadeias de 3 a 5 métodos auxiliares em arquivos diferentes e contêineres exóticos.
- Fontes que o NEXUS **não** reconhece (`System.getenv`, `Properties`, resultado de banco de dados, `getQueryString` com `split`): 40 de 185. Se variáveis de ambiente e valores de banco são "não confiáveis" é decisão de política do usuário, não só técnica.
- **Falsos positivos idênticos em todas as fontes (36 de 185):** um método auxiliar que recebe `String` e a leva ao SQL é acusado mesmo quando todos os chamadores passam uma constante. É a limitação já registrada no ADR 0012 ("parâmetro tratado como não confiável sem olhar os chamadores"), agora medida: cerca de 19% de falso positivo.

**Depois dos resumos de sumidouro e das fontes de ambiente e banco (ADR 0015),** o mesmo Juliet, sem outro ajuste:

| Conjunto | Acerto | Falso positivo | Pontuação |
|---|---|---|---|
| Juliet CWE-89, antes | 46,8% | 19,5% | 0,274 |
| Juliet CWE-89, depois | 57,7% (1.280 de 2.220) | 0,0% (0 de 2.220) | 0,577 |
| OWASP Benchmark, depois | 53,3% | 10,8% | 0,425 (inalterado) |

Por fonte, 116 de 185 famílias em todas as fontes agora reconhecidas, inclusive ambiente, propriedades e banco; `getQueryString` fica em 4 de 185 porque o valor passa por `String.split` (um array), que o analisador não segue. Os 69 casos restantes por fonte são variantes estruturais: campos da classe, contêineres exóticos e fluxo por sobrescrita ou interface.

**Cuidado com o 0,0% de falsos positivos:** os métodos "good" do Juliet são simples (constantes e consultas parametrizadas). O Benchmark, que tem armadilhas mais variadas, mantém 10,8%. Os dois números juntos descrevem o analisador melhor do que qualquer um sozinho. O Juliet continua sendo um conjunto sintético: o risco de ajuste não desapareceu, só mudou de lugar, pois a correção foi motivada pelo que ele mostrou.

**Depois do fluxo por campos da própria classe (ADR 0016),** Juliet: acerto de 57,7% para 59,6% (1.324 de 2.220), falsos positivos 0,0%; Benchmark inalterado (53,3% / 10,8%, 0,425). O ganho é pequeno porque só campos da mesma classe com fonte externa são seguidos; o Benchmark não usa campos.

## Terceira medição: código real do WebGoat (29/11/2026)

**Por quê.** Benchmark e Juliet são sintéticos e o analisador foi ajustado olhando para eles. O terceiro conjunto é código de aplicação escrito por pessoas, com framework próprio.

**Como.** `WebGoat-Lessons` (branch `master`, 21/11/2016, GPL-2.0, fora do repositório) compilado com `javac` 21 contra os JARs do WebGoat 7.1 do Maven Central (`-proc:none`, nada do projeto é executado; duas classes `sun.misc.BASE64*` foram substituídas por stubs só para compilar). Ficaram de fora os módulos que não compilam ou duplicam classes (`lesson-converter`, `xxe`, `blind-script`, `http-only` e as pastas `instructor` repetidas). Os rótulos vieram de um agente separado que leu só o código-fonte, sem ver nenhuma saída do NEXUS: 98 chamadas de banco no escopo, 17 `VULNERABLE`, 74 `SAFE`, 7 `UNCLEAR` (excluídas da conta, por dependerem de configuração fora do código). Conferi à mão quatro dos rótulos `VULNERABLE` (`SqlNumericInjection`, `SqlStringInjection`, `BlindNumericSqlInjection`, `ThreadSafetyProblem`) e concordam. Pontuação: `scripts/webgoat_eval.py`.

| Configuração | Acerto | Falso positivo | Pontuação |
|---|---|---|---|
| Só as lições (0 de 17; 1 de 74) | 0,0% | 1,4% | −0,014 |
| Lições + `webgoat-container` (6 de 17; 1 de 74) | 35,3% | 1,4% | 0,339 |

**O que mostrou.** O número é bem pior que no Benchmark (0,425) e no Juliet (0,596), como se temia:

- As lições leem a entrada por um invólucro do próprio projeto (`ParameterParser.getRawParameter`), não por `HttpServletRequest`. Analisando só as lições, o invólucro é desconhecido e quase nada é achado. Com o container junto, os resumos de retorno o reconhecem, e o acerto sobe para 6 de 17.
- Confirmado lendo o código: `getRawParameter(nome, padrão)` chama `getRawParameter(nome)`, ou seja, dois níveis de resumo de retorno, que o analisador não segue (limitação do ADR 0013). Explica `BlindNumericSqlInjection` e `BlindStringSqlInjection`.
- **Defeito encontrado:** a coleta de campos do ADR 0016 não usa os resumos de retorno (`collectFieldSources` recebe um mapa vazio). Por isso um campo gravado com `getRawParameter(...)` não é seguido. Explica `SqlNumericInjection`, `SqlStringInjection` e `ThreadSafetyProblem`, e é um erro meu, não uma limitação aceita.
- Prováveis, não verificadas uma a uma: `BackDoors` (valor passa por `String.split`), `MaliciousFileExecution` (nome do arquivo enviado, `FileItem.getName`) e `ChallengeScreen` (valor de cookie decodificado por método próprio).
- O único falso positivo (`DefaultLessonAction.isAuthorized`) tem como hipótese uma chamada pelo tipo de uma subclasse, que a busca por dono simbólico não vê; não foi verificado.

**Cuidados.** Um conjunto de 98 chamadas é pequeno: 6 de 17 tem intervalo largo. Os rótulos são de um único avaliador automático, com conferência manual de quatro casos. Como esta medição já apontou o defeito dos campos, corrigi-lo e medir de novo faz do conjunto um segundo conjunto de ajuste; o número acima, anterior a qualquer correção, é o que vale como medida independente.

**Depois dos resumos em vários níveis e da coleta de campos com resumos (ADR 0017),** WebGoat (lições + container): 11 de 17 vulneráveis (64,7%), 1 falso positivo em 74 (1,4%), pontuação 0,633. Só as lições, sem o container: 0 de 17, pois o invólucro de entrada não está no JAR. Benchmark (0,425) e Juliet (0,596) não mudaram. **Este conjunto serviu para achar e corrigir o defeito, então já é conjunto de ajuste:** a medida independente continua sendo a anterior (6 de 17). Seis vulneráveis seguem sem achado; as causas prováveis (`String.split`, nome de arquivo enviado, cookie decodificado por método próprio) não foram verificadas uma a uma. A análise do WebGoat passou a emitir 1 `SQL_FLOW_SKIPPED`, cuja origem (cadeia acima de 4 níveis ou método perdido) não investiguei.

**Depois de `String.split` e das fontes de upload (ADR 0018),** Juliet: acerto de 59,6% para 74,5% (1.655 de 2.220), falsos positivos 0,0%, pontuação 0,745. Benchmark inalterado (0,425). WebGoat com container: 16 de 17 (94,1%), 1 falso positivo em 74, pontuação 0,927. O ganho do Juliet vem dos 468 arquivos que usam `data.split("-")` (e corrobora a correção por fora do WebGoat); o do WebGoat vem de três casos de `split` e dois de nome de arquivo enviado. Como as duas correções nasceram do WebGoat, o WebGoat já não mede nada independente; o Juliet também foi usado para ajustar, então **nenhum dos três conjuntos é mais independente**. Falta um quarto conjunto, nunca visto, para medir de novo. O único caso vulnerável restante do WebGoat (`ChallengeScreen`) passa o cookie por um decodificador base64 que usa `new String(byte[])`, não seguido.

## Quarta medição: OWASP Security Shepherd (29/11/2026)

**Por quê.** Os três conjuntos anteriores já tinham servido para ajustar o analisador. Este é um quarto conjunto, nunca visto antes da medição, e **nenhuma mudança foi feita no analisador depois de ver o resultado**.

**Como.** OWASP Security Shepherd (commit `4af7755`, 28/11/2026, GPL-3.0, fora do repositório): servlets Java 17 de uma plataforma de treino, 174 fontes, compilados com `javac` contra as dependências baixadas por `mvn dependency:copy-dependencies` (só baixa JARs; o build do projeto não foi executado), 186 classes, nenhum erro. Os rótulos vieram de um agente separado que leu só o código-fonte, antes de eu olhar a saída do NEXUS: 160 chamadas de banco, 14 `VULNERABLE`, 143 `SAFE`, 3 `UNCLEAR` (as três `executeUpdate(data)` do `Setup`, que lê scripts SQL embutidos no classpath; excluídas da conta). Pontuação com o mesmo `scripts/webgoat_eval.py`.

| Conjunto | Acerto | Falso positivo | Pontuação |
|---|---|---|---|
| Security Shepherd | 92,9% (13 de 14) | 0,0% (0 de 143) | 0,929 |

**O que mostrou.** O único caso perdido (`UrlAccess3UserList`) repete o padrão do `ChallengeScreen` do WebGoat: o valor do cookie passa por `Base64.decodeBase64` e vira texto com `new String(byte[], "UTF-8")`, que o analisador não segue. São dois casos reais em dois conjuntos diferentes, o que torna esse padrão o próximo candidato claro.

**Cuidados.** 14 casos vulneráveis é pouco (13 de 14 tem intervalo largo). Quase todos os 143 `SAFE` são consultas constantes com `?`, que qualquer analisador acerta, então 0 de 143 diz pouco sobre falsos positivos em código difícil. O rotulador gerou a tabela por script, com correções manuais, deduziu o texto constante de muitos casos `SAFE` pela busca e não leu o texto completo de todos; os nomes de método vêm de expressão regular. Conferi à mão apenas o caso perdido. Vários `VULNERABLE` dependem de filtros fracos (`SqlFilter`, validação de e-mail) que o analisador não avalia: acerta por concatenar valor da requisição, não por julgar o filtro. Servlets de treino têm estilo uniforme (parâmetro lido e concatenado), mais fácil que código de produção.

## Quinta medição: WebGoat atual, reescrita em Spring Boot (29/11/2026)

**Como.** WebGoat (commit `4e98f1c`, 09/11/2026, fora do repositório), 334 fontes, 392 classes compiladas com `javac` 24 e o processador do Lombok contra as dependências baixadas pelo `mvn dependency:copy-dependencies`. É código reescrito (controladores Spring, parâmetros `@RequestParam`, `JdbcTemplate` e JDBC), diferente das lições de 2016 e nunca visto antes. Rótulos de um agente que só leu o fonte: 31 chamadas de banco, 14 `VULNERABLE`, 14 `SAFE`, 3 `UNCLEAR` (nome de usuário limitado por regex, filtro de aspas simples sem desvio visto; excluídos).

**Primeira leitura (antes de qualquer mudança no analisador):** o script de pontuação deu 12 de 14 e 2 falsos positivos de 14, e conferi cada caso lendo o código: os 2 falsos positivos e 1 dos 2 perdidos eram erros do meu script, não do analisador. O NEXUS achava `SqlInjectionLesson6a` no controlador, citando o auxiliar `injectableQuery`, enquanto a linha rotulada era a do `executeQuery` mais abaixo na cadeia; e um achado do chamador de um método com uma linha vulnerável e outra segura era cobrado nas duas. Corrigi o script (crédito só à linha vulnerável do auxiliar; cadeia de auxiliares lida do rótulo; classe aninhada ou anônima conta para a classe externa) **depois de ver o resultado**, o que é uma decisão minha e fica declarada. Com as regras corrigidas: **13 de 14 (92,9%), 0 falsos positivos em 14.** O caso realmente perdido: `JWTHeaderKIDEndpoint`, em que o valor vem de `header.get("kid")` de um `JwsHeader` da biblioteca JJWT, e o analisador só reconhecia `java.util.Map.get`.

**Primeira leitura somada (Security Shepherd + WebGoat atual, antes de corrigir):** 26 de 28 vulneráveis (92,9%), 0 de 157 falsos positivos. É a melhor estimativa independente que temos, ainda com a ressalva de que são 28 casos, de aplicações de treino e de rótulos de um único avaliador.

**Depois das correções (ADR 0019),** com `new String(byte[])`, decodificadores base64 e `get(Object)Object` em qualquer dono: Security Shepherd 14 de 14, WebGoat atual 14 de 14, WebGoat de 2016 17 de 17; falsos positivos 0 de 143, 0 de 14 e 1 de 74; Benchmark (0,425) e Juliet (0,745) inalterados. **Esses três conjuntos agora são conjuntos de ajuste** e os 100% não são uma estimativa: servem de regressão. Para medir de novo é preciso um sexto conjunto nunca visto.

## Erratum: o falso positivo de 0,0% no Juliet estava contado errado (30/11/2026)

O pontuador `scripts/juliet_eval.py` reconhecia a variante de classe `_good\d*`. As classes `_81_goodG2B` e `_81_goodB2G` do
Juliet (uma classe abstrata com a falha escrita no método sobrescrito) não casavam, e seus achados caíam em "outros
achados" (60). Com a expressão corrigida (`_good\w*`) esses 60 são famílias com achado no ramo bom:

| Juliet CWE-89 (código de 29/11/2026, ADR 0020) | Acerto | Falso positivo | Pontuação |
|---|---|---|---|
| como publicado | 74,5% (1.655 de 2.220) | 0,0% (0 de 2.220) | 0,745 |
| contado corretamente | 74,5% (1.655 de 2.220) | 2,7% (60 de 2.220) | 0,718 |

A causa é a limitação já declarada nos achados: o parâmetro do método que sobrescreve é tratado como não confiável porque
nada no artefato o chama pelo tipo da subclasse (a chamada é feita pelo tipo da classe base). Os números do Juliet SQL que
aparecem acima, e os do Benchmark e dos conjuntos reais, não são afetados pelo erro. Os falsos positivos de 0,0% citados
nas etapas anteriores devem ser lidos como 2,7%.

## Correções do motor: `getHeaderNames`, base64 e `switch` por constante (30/11/2026, ADR 0023)

OWASP Benchmark SQL: acerto de 53,3% para 62,5% (145 para 170 de 272) e falso positivo de 10,8% para 0,0% (25 para 0 de 232); pontuação
de 0,425 para 0,625. Os 25 falsos positivos desapareceram; no caminho, todos os falsos positivos do mesmo conjunto estavam no idioma `switch` sobre `charAt` de um texto constante, e não separei quanto de cada correção vem para o SQL. **O Benchmark é o conjunto em que o defeito foi
visto, então esses números são de ajuste.** Juliet CWE-89 (74,5% e 2,7%), Shepherd (14 de 14, 0 de 143), WebGoat atual (14 de 14, 0 de 14) e
WebGoat 2016 (17 de 17, 1 de 74) ficaram idênticos, e os achados de SQL nos três projetos reais continuam 14, 18 e 2. Tabela completa em `docs/AVALIACAO_CAMINHO.md`.

## Listas e mapas com estado conhecido (01/12/2026, ADR 0027)

OWASP Benchmark SQL: acerto de 62,5% (170 de 272) para 82,0% (223 de 272), falso positivo mantido em 0,0% (0 de 232); pontuação de 0,625 para 0,820. Os idiomas eram `add`, `add`, `add`, `remove(0)`, `get(0 ou 1)` (275 casos) e `put`/`get` com chave literal. **O Benchmark é conjunto de ajuste.** Juliet, Shepherd, WebGoat, `java-sec-code`, `dvja`, `kafdrop` e os exemplos comuns ficaram idênticos. **Ressalva:** estes números são da versão anterior às duas correções da revisão independente (lambda que captura o contêiner e embaralhamento de pilha). Essas correções só deixam o modelo mais conservador, mas a medição completa depois delas **não foi repetida**: o sistema encerrou o processo por falta de memória. Está pendente.
