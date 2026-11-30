# 0022. Caminho de arquivo e SSRF pelo motor de fluxo

Data: 30/11/2026. Estado: aceita para o primeiro corte; medição em `docs/AVALIACAO_CAMINHO.md`. Segue o roteiro dos ADR 0020 e 0021.

## Contexto

O motor de fluxo (ADR 0004 a 0019) responde uma pergunta: um valor que veio de fora (parâmetro, API de entrada, ambiente,
banco) chega ao argumento de uma chamada perigosa? Hoje a "chamada perigosa" é só de SQL. Duas outras classes de falha
têm exatamente a mesma forma e não precisam de motor novo:

- **Caminho de arquivo** (CWE-22, 23, 36): o valor vira o caminho de `new File(...)`, `FileInputStream`, `Paths.get` e afins.
- **SSRF** (CWE-918): o valor vira o endereço de `new URL(...)`, `URI.create(...)` ou de um cliente HTTP.

Entradas, propagadores, resumos de retorno, campos da própria classe e poda por constantes já existem e já foram medidos para
SQL. O que falta é saber **qual destino** cada achado atingiu.

## Decisão (primeiro corte)

**Família de destino.** O destino passa a ter uma família (`SQL`, `PATH`, `SSRF`). A tabela de destinos, os resumos de
destino (`sinkParams`) e os fluxos carregam a família; as entradas, os propagadores e a poda não mudam. SQL continua
exatamente como está (mesma tabela, mesmo argumento, mesma saída).

| Família | Destinos (primeiro corte) | Argumentos que contam | Achado |
|---|---|---|---|
| `PATH` | `java.io.File.<init>(String)` e `(String, String)`, `FileInputStream`, `FileOutputStream`, `FileReader`, `FileWriter`, `RandomAccessFile` com `String`; `java.nio.file.Paths.get`, `Path.of`; `Files.newInputStream`, `newOutputStream`, `readAllBytes`, `readString`, `lines`, `write`, `delete` com `Path` vindo de `Paths.get` | todo argumento `String` | `PATH_TRAVERSAL_CANDIDATE` |
| `SSRF` | `java.net.URL.<init>(String)`, `java.net.URI.create`, `RestTemplate.getForObject/getForEntity/postForObject/postForEntity/exchange/put/delete` (primeiro `String`), `org.jsoup.Jsoup.connect` | primeiro argumento `String` | `SSRF_CANDIDATE` |

Os achados reutilizam o modelo de evidência e `INFERRED`, como `SQL_INJECTION_CANDIDATE`: dizem que um valor de fora chega
ao destino, não que há vulnerabilidade. Valor concatenado a um prefixo constante (`TESTFILES_DIR + param`) conta, porque
o prefixo não impede `../`.

**Limites declarados no próprio achado.** Não se sabe se há validação (`normalize`, lista permitida, `startsWith`) entre a
entrada e o destino; o motor não avalia condições. Para SSRF, não se sabe se o esquema ou o host é restringido.

## Fora de escopo do primeiro corte

Injeção de comando (`Runtime.exec`, `ProcessBuilder`: mesma forma, entra depois com os rótulos de `cmdi` do Benchmark e do
CWE-78 do Juliet), redirecionamento aberto, `XPath`, `LDAP`, `ClassLoader.getResource`, `ZipEntry` (zip slip, que tem forma
diferente: o valor vem do arquivo e não do pedido) e chamada HTTP por `WebClient`/`HttpClient` encadeados por construtor.

## Dados para medir (nenhum rótulo é meu)

| Conjunto | Origem | Casos |
|---|---|---|
| OWASP Benchmark 1.2 | gabarito oficial, categoria `pathtraver` | 268 (133 reais) |
| Juliet Java 1.3 | CWE-23 e CWE-36, por construção (`bad` e `good*`) | 1.448 arquivos |
| Código real | conjunto nunca visto, rotulado por agente que só lê o fonte | a rotular |

Benchmark e Juliet não têm SSRF; SSRF só é medido em código real, com poucos casos, e fica marcado como sem
medida independente. A primeira leitura de cada conjunto vale como independente; ajustes depois dela são declarados e o
conjunto passa a ser de ajuste.

## Critérios de aceite

| ID | Critério | Verificação |
|---|---|---|
| A01 | SQL inalterado: Benchmark 0,425, Juliet 0,745, e os conjuntos reais idênticos | rodadas antes e depois |
| A02 | Cada família acusa o padrão em bytecode gerado e não acusa a variante com valor constante | testes com bytecode gerado |
| A03 | O valor de um parâmetro que chega a um auxiliar que chega ao destino é achado na chamada (`viaHelper`), por família | teste |
| A04 | Medição no Benchmark (`pathtraver`) e no Juliet (CWE-23 e 36) publicada com acerto, falso positivo e ajustes | `docs/AVALIACAO_CAMINHO.md` |
| A05 | Medição em código real nunca visto, rotulada às cegas, publicada com os limites do rotulador | idem |
| A06 | Esteira: revisão independente de leitura, PIT e gate | execução |

## Resultado do primeiro corte (30/11/2026)

Implementado e medido, sem ajuste depois da primeira leitura. A01: SQL inalterado (Benchmark 0,425; Juliet com o mesmo acerto,
conforme o erratum de `docs/AVALIACAO_SQLI.md`; 14, 18 e 2 achados nos três conjuntos reais). A04: Benchmark `pathtraver` 37,6% de acerto e 17,0% de
falso positivo; Juliet CWE-23 e 36, 74,5% e 2,7%. A05: três conjuntos reais, 17 de 22 vulneráveis e 21 falsos positivos em 261 casos
seguros (limite superior). A06: revisão independente (cinco pontos corrigidos), PIT e gate. Dois ajustes do que o ADR dizia:
`new URL` com várias `String` usa o host, e o modo de `RandomAccessFile` não conta. Fora do corte e ainda abertos: injeção de
comando, vetores em `Paths.get`, e os erros de entrada e propagação do motor que o Benchmark mostrou (`getHeaderNames`, `encodeBase64`,
`switch` sobre `charAt` constante), que valem para SQL e caminho e serão uma etapa à parte porque mudam o SQL.
