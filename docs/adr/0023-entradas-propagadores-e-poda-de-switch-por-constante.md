# 0023. Entradas, propagadores e poda de `switch` por constante

Data: 30/11/2026. Estado: aceita; medição em `docs/AVALIACAO_CAMINHO.md` e `docs/AVALIACAO_SQLI.md`. Segue o ADR 0022.

## Contexto

A medição de caminho de arquivo no OWASP Benchmark (ADR 0022) repetiu os erros que o SQL já tinha no mesmo conjunto, porque
as causas estão no motor e não no destino. Uma contagem dos casos perdidos e dos falsos positivos de `pathtraver`:

- 83 perdidos: `Base64.encodeBase64` antes de `decodeBase64` (23), `getHeaderNames` que não é entrada conhecida (14), listas e
  mapas (29), fábrica `ThingFactory` (17), `new File(File, String)` (8). As causas se sobrepõem.
- 23 falsos positivos, todos no idioma `switch` sobre `charAt` de uma constante, que decide qual ramo roda; o valor perigoso
  está só num ramo que nunca executa.

## Decisão

Três correções pequenas, todas no motor de fluxo, valendo para SQL e para as outras famílias:

1. **`getHeaderNames`** passa a ser leitura de entrada (nomes de cabeçalho vêm do cliente), no `HttpServletRequest` de
   `javax` e de `jakarta`, ao lado de `getHeader` e `getHeaders`.
2. **Codificadores base64 são propagadores de valor**, como os decodificadores já são: `Base64.encodeBase64`,
   `encodeBase64String`, `encodeBase64URLSafe`, `encodeBase64URLSafeString` (commons-codec) e `Base64$Encoder.encode` e
   `encodeToString` (JDK). Todo argumento, inclusive os bytes, passa ao valor devolvido.
3. **Poda de `switch` por constante.** O `ConstantPruner` passa a conhecer constantes de texto (`LDC`), a avaliar
   `String.charAt(int)` sobre texto e índice constantes e a decidir `TABLESWITCH` e `LOOKUPSWITCH` cuja chave é constante,
   trocando o `switch` por `POP` e `GOTO` do rótulo escolhido. Chave que não é constante, laços e valores que se juntam
   continuam mantendo todos os ramos.

## Fora de escopo

Listas e mapas (29 casos; é um modelo de contêiner, outra etapa), `ThingFactory` (fábrica própria do Benchmark; seguir seria
ajuste ao conjunto, não generalização), e qualquer avaliação de condição que não seja de constantes.

## Como medir sem se enganar

O Benchmark e o Juliet são os conjuntos em que o defeito foi visto; a medida depois da correção neles **é de ajuste**. O que
mostra se a correção generaliza é o que não foi visto: o `java-sec-code`, o Shepherd e o WebGoat atual (todos já medidos para
SQL, caminho e SSRF, com rótulos de outra pessoa) e o número de achados de SQL, que não pode cair onde há vulnerabilidade rotulada.

## Critérios de aceite

| ID | Critério | Verificação |
|---|---|---|
| A01 | `getHeaderNames`, os codificadores base64 e o `switch` por constante têm teste com bytecode gerado, com controle positivo e negativo | testes |
| A02 | Nos conjuntos rotulados de código real (SQL do Shepherd, WebGoat atual e WebGoat 2016; caminho e SSRF nos três) nenhum vulnerável deixa de ser achado | rodadas antes e depois |
| A03 | Os falsos positivos do Benchmark e do Juliet não aumentam | rodadas |
| A04 | O ganho e a perda de cada conjunto são publicados, com o Benchmark e o Juliet marcados como de ajuste | `docs/AVALIACAO_SQLI.md` e `docs/AVALIACAO_CAMINHO.md` |
| A05 | Esteira: revisão independente de leitura, PIT e gate | execução |

## Resultado (30/11/2026)

A02 e A03 cumpridos: nenhum vulnerável rotulado deixou de ser achado e os falsos positivos não aumentaram em conjunto algum. Benchmark SQL
0,425 para 0,625 e `pathtraver` 0,206 para 0,602, sem falso positivo; os dois são conjuntos de ajuste. Revisão independente de leitura: nenhum defeito
de lógica; três observações aceitas e tratadas (o teste do `switch` agora faz cada destino, um por vez, carregar o parâmetro; chave por soma de
constantes e por variável com dois valores; codificadores de texto `URLSafeString`). Não cobertos: chave de campo ou de chamada, `switch` dentro de laço
e `Base64$Encoder.encode(byte[], byte[])`, que devolve um inteiro.
