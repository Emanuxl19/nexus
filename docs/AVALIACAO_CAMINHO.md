# Avaliação dos achados de caminho de arquivo e SSRF

Objetivo: medir, com gabarito de outros, o que `PATH_TRAVERSAL_CANDIDATE` e `SSRF_CANDIDATE` (ADR 0022) acertam e erram.
Os dois usam o mesmo motor de fluxo do SQL, com outros destinos. **Nada foi ajustado para eles antes da medição**: todos os
números abaixo são de primeira leitura e independentes (o motor foi ajustado só com SQL).

## Como reproduzir

1. Benchmark: `nexus analyze bm-classes.jar --out saida --format json` e
   `python scripts/owasp_benchmark_eval.py expectedresults-1.2.csv saida/nexus-report.json pathtraver`.
2. Juliet CWE-23 e CWE-36 (1.444 fontes, compilados com `-proc:none`):
   `python scripts/security_eval.py saida/nexus-report.json`.
3. Código real: três projetos compilados por inteiro (Security Shepherd, WebGoat atual, `java-sec-code`), cada um rotulado
   por um agente que só leu o fonte, sem ver o NEXUS (`VULN`, `SAFE`, `UNCLEAR`, por ocorrência de destino):
   `python scripts/security_real_eval.py rotulos.tsv saida/nexus-report.json`.

## Resultado (primeira leitura, sem ajuste)

| Conjunto | Acerto | Falso positivo |
|---|---|---|
| OWASP Benchmark `pathtraver` (268 casos) | 50 de 133 (37,6%) | 23 de 135 (17,0%) |
| Juliet CWE-23 e 36 (888 famílias) | 662 de 888 (74,5%) | 24 de 888 (2,7%) |
| Security Shepherd (169 ocorrências) | 0 vulneráveis no fonte | 8 de 169 achados |
| WebGoat atual (80 ocorrências) | 5 de 6 (caminho 5 de 5, SSRF 0 de 1) | 7 de 74 seguros |
| `java-sec-code` (37 ocorrências) | 12 de 16 (caminho 7 de 7, SSRF 5 de 9), 3 `UNCLEAR` achados | 6 de 18 seguros |
| **Código real, juntos** | **17 de 22 (77%)** | **21 de 261 (8,0%)** |

Pontuação por método (o rotulador marca a ocorrência; o NEXUS reporta o método). Quando há dois rótulos no mesmo método e só um é
vulnerável, o rótulo seguro também aparece como achado: **o falso positivo de código real é um limite superior**. Um achado
`viaHelper` (no chamador que passa o valor) dá crédito ao auxiliar onde o rotulador marcou o destino; essa regra foi
acrescentada ao pontuador depois de ver a primeira leitura do `java-sec-code`, e está declarada aqui.

## O que explica o Benchmark (37,6% e 17,0%)

Os erros repetem os do SQL no mesmo conjunto, porque vêm do motor e não do destino:

- **Perdidos (83):** `Base64.encodeBase64` antes de `decodeBase64` (23), listas e mapas (29), `getHeaderNames` que não é entrada
  conhecida (14), fábrica `ThingFactory` (17) e `new File(File, String)` com a base constante (8, alguns coincidem com outros).
- **Falsos positivos (23, todos):** o idioma `switch` sobre `charAt` de uma constante, que decide qual ramo roda e o motor não
  avalia; o valor perigoso está só num ramo que nunca executa.

Nenhuma dessas causas é do caminho; consertar entradas e propagadores do motor melhora SQL e caminho juntos, e é o passo
seguinte (separado, porque o critério A01 exige o SQL inalterado nesta etapa).

## O que explica o Juliet

- 30 de 37 famílias de cada tipo são achadas; as outras passam o valor por campo de outro objeto, coleção ou classe abstrata.
- `getQueryString_Servlet` acha 1 de 37 por família, contra 30 das outras fontes; causa não investigada.
- Os 24 falsos positivos são a família `_81`: a classe abstrata sobrescrita, cujo parâmetro o motor trata como não confiável
  (limite declarado no achado).

## Erro do pontuador SQL, achado nesta etapa

Ao escrever o pontuador do Juliet para caminho, a expressão de variante `_good\w*` pegou classes `_81_goodG2B` que o
pontuador do SQL ignorava (`_good\d*`). Corrigido; o falso positivo do SQL no Juliet é 2,7% (60 de 2.220) e não 0,0%.
Ver o erratum em `docs/AVALIACAO_SQLI.md`.

## Código real: o que se vê

- **Caminho:** todos os 12 vulneráveis do WebGoat e do `java-sec-code` (upload de arquivo, `getImage`, zip slip) foram
  achados. Os falsos positivos são nomes lidos de configuração (o motor trata propriedades como fonte `ENVIRONMENT`), nome de
  usuário com alfabeto restrito e um caminho `/tmp/<uuid>` com sufixo do nome do arquivo enviado.
- **SSRF:** 5 de 10. Perde `Hutool` e `HttpAsyncClients` (clientes que não estão na tabela), `DnsRebind`, o `jku` do
  JWT (a URL vem de dentro do token) e o proxy por websocket (destino não coberto). O falso positivo recorrente é
  `new URL(String)` só para ler `getHost()`/`getPath()`: o destino construtor não faz requisição, e o motor não distingue.
- **Rótulo do leitor:** o do Shepherd não achou nenhum caso vulnerável (162 caminhos e 7 endereços seguros), então ali só se
  mede falso positivo. No `java-sec-code`, o leitor marcou como `SAFE` os pontos protegidos por um gancho de socket
  (`startSSRFHook`) e como `UNCLEAR` os de `ImageIO` e `IOUtils`.

## Revisão independente e correções

Um revisor que só leu o código confirmou cinco pontos, corrigidos com teste; as medições acima foram repetidas depois
e não mudaram (nenhum dos conjuntos tem a forma que as correções tocam):

1. Classes que só abrem arquivo passaram a ser retidas para a segunda passada e gastavam o limite de 256 MB das classes SQL,
   o que podia fazer um artefato grande perder fluxos de SQL entre classes. Agora têm um limite próprio (`takeRetainedOtherBytes`);
   um teste mostra uma classe de SQL retida depois de uma classe de arquivo com o limite do tamanho da classe de SQL.
2. `new URL(protocolo, host, ...)` tinha como destino o protocolo; com três ou mais `String` o destino é o host.
3. O modo de `RandomAccessFile` (`"r"`, `"rw"`) não é caminho; só o primeiro `String` conta.
4. Uma asserção vazia e várias fracas nos testes; agora cada destino é conferido pelo seu dono e nome, há controle positivo
   ao lado do caso constante, e o analisador é testado com os três tipos de achado.
5. As chaves de resumo por família usavam `|`, que pode estar em nome de classe; agora é `;`, que não pode.

Não corrigido, declarado: `Paths.get(base, String...)` só vê o primeiro argumento (o vetor não é seguido); e o pontuador de
código real casa por família, classe e nome de método (sem sobrecarga), então dois rótulos no mesmo método dão o mesmo
resultado e o falso positivo é limite superior.

## Correções do motor vistas aqui (ADR 0023, 30/11/2026)

Os erros do Benchmark eram do motor, e três correções pequenas os atacam: `getHeaderNames` como entrada, codificadores base64
como propagadores (como os decodificadores já eram) e a poda de `switch` sobre `charAt` de texto constante no `ConstantPruner`.
O Benchmark é o conjunto em que o defeito foi visto, então **os números dele depois da correção são de ajuste**; o que mostra
que a correção não estraga é o que não mudou nos outros conjuntos.

| Conjunto | Antes (ADR 0022) | Depois (ADR 0023) |
|---|---|---|
| Benchmark SQL (504) | acerto 53,3%, falso positivo 10,8% (0,425) | acerto 62,5% (170 de 272), falso positivo 0,0% (0 de 232) (0,625) |
| Benchmark `pathtraver` (268) | acerto 37,6%, falso positivo 17,0% (0,206) | acerto 60,2% (80 de 133), falso positivo 0,0% (0 de 135) (0,602) |
| Juliet SQL, CWE-23 e CWE-36 | 74,5% e 2,7% | iguais |
| Juliet crypto (ADR 0021) | 72,9% e 12,0% | iguais |
| Shepherd SQL (rótulos de 29/11) | 14 de 14, FP 0 de 143 | igual |
| WebGoat atual SQL | 14 de 14, FP 0 de 14 | igual |
| WebGoat 2016 SQL | 17 de 17, FP 1 de 74 | igual |
| Caminho e SSRF, código real (3 projetos) | 17 de 22, FP 21 de 261 | igual |
| Achados de SQL nos três projetos | 14, 18 e 2 | iguais |

Os 23 falsos positivos de caminho do Benchmark estavam todos no idioma do `switch` sobre `charAt`; com ele decidido, os 23 de caminho e
os 25 de SQL desaparecem (não separei, nos de SQL, quanto vem de cada uma das três correções). Nenhum vulnerável rotulado deixou de ser achado em conjunto algum. O que ainda falta no
Benchmark é o que o ADR 0023 deixou de fora (listas e mapas, `ThingFactory`).

## Listas e mapas com estado conhecido (ADR 0027, 01/12/2026)

Benchmark `pathtraver` (conjunto de ajuste): acerto de 60,2% (80 de 133) para 78,2% (104 de 133), falso positivo mantido em 0,0%; pontuação de 0,602 para 0,782. Os 29 que restam perdidos são principalmente `ThingFactory`, que o ADR 0023 deixou de fora de propósito. O caminho e o SSRF em código real ficaram idênticos (17 de 22 e 21 de 261). **Ressalva:** estes números são da versão anterior às duas correções da revisão independente (lambda que captura o contêiner e embaralhamento de pilha). Essas correções só deixam o modelo mais conservador, mas a medição completa depois delas **não foi repetida**: o sistema encerrou o processo por falta de memória. Está pendente.

## Limites

- Um leitor, uma leitura por conjunto, sem segunda opinião; rótulo de projeto de ensino segue o que o código faz.
- Poucos casos vulneráveis em código real (22): a faixa de confiança é larga.
- SSRF só tem medida em código real, sem conjunto rotulado por terceiros (o Benchmark não tem SSRF).
- Validação entre a entrada e o destino (`normalize`, lista permitida, `startsWith`, verificação de host) não é avaliada.
- O destino `new URL(String)` é construtor: o achado diz que o valor chega ao endereço, não que a requisição acontece.
