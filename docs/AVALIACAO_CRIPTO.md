# Avaliação dos achados de criptografia fraca, aleatoriedade, segredo fixo e cookie

Objetivo: medir, com conjuntos que têm gabarito próprio, o que os quatro achados do ADR 0021 acertam e erram:
`WEAK_CRYPTO_CANDIDATE`, `WEAK_RANDOM_CANDIDATE`, `HARDCODED_SECRET_CANDIDATE` e `INSECURE_COOKIE_CANDIDATE`. Nenhum
rótulo é meu. Os números vêm de execuções reais; não há promessa de que valham para outro código.

## Como reproduzir

1. OWASP Benchmark 1.2 e seu `expectedresults-1.2.csv`, compilados e empacotados como na `docs/AVALIACAO_SQLI.md`.
   `nexus analyze bm-classes.jar --out saida --format json` e, por categoria:
   `python scripts/owasp_benchmark_eval.py expectedresults-1.2.csv saida/nexus-report.json crypto`
   (também `hash`, `weakrand` e `securecookie`; cada categoria usa o achado correspondente).
2. Juliet Java 1.3 (domínio público): extrair do zip os CWE 259, 321, 327, 328, 338, 614, 759 e 760 com
   `testcasesupport` e a pasta `lib`, compilar com `-proc:none`, empacotar as classes e rodar
   `python scripts/security_eval.py saida/nexus-report.json`. A unidade é a família de um caso (arquivos `a`, `b`, ...
   e `_bad`/`_good*` de um mesmo número); acerto = famílias com achado em `bad*`, falso positivo = famílias com
   achado em `good*` entre as que têm variante boa.
3. Tudo fora deste repositório. Nada do artefato analisado é executado.

## Primeira leitura (antes de qualquer ajuste)

| Conjunto | Acerto | Falso positivo |
|---|---|---|
| Benchmark `crypto` | 130 de 130 | 0 de 116 |
| Benchmark `hash` | 89 de 129 (69,0%) | 0 de 107 |
| Benchmark `weakrand` | 218 de 218 | 0 de 275 |
| Benchmark `securecookie` | 36 de 36 | 0 de 31 |
| Juliet CWE-327 (DES, 3DES) | 34 de 34 | 34 de 34 |
| Juliet CWE-328 (MD2, MD5, SHA-1) | 51 de 51 | 0 de 51 |
| Juliet CWE-338 (`Math`, `util`) | 34 de 34 | 0 de 34 |
| Juliet CWE-259 `driverManager` | 10 de 37 | 0 |
| Juliet CWE-259 `kerberosKey` e `passwordAuth` | 0 de 37 cada | 0 |
| Juliet CWE-321 | 10 de 37 | 0 |
| Juliet CWE-614 | 0 de 17 | 0 |

## O que cada desvio é

- **Benchmark `hash` (40 perdidos).** O algoritmo vem de `benchmark.properties` (`hashAlg1=MD5`) e o bytecode só
  mostra o valor padrão (`SHA512`). O detector só vê algoritmo constante, como diz o próprio achado.
- **Juliet CWE-327 (falso positivo de 100%).** O caso bom usa `Cipher.getInstance("AES")`. Sem modo, o Java usa
  `AES/ECB/PKCS5Padding`, então a regra do ADR 0021 acusa. O gabarito do Juliet diz que é seguro. Mantive a regra
  (é ECB de fato) e registro a discordância: esse é o único falso positivo do Juliet.
- **Juliet CWE-614.** O caso ruim nunca chama `setSecure`; o ADR 0021 deixou isso fora do primeiro corte.
- **Juliet CWE-259 `passwordAuth` e `kerberosKey`.** `PasswordAuthentication` e `KerberosKey` não eram destinos.

## O que mudei depois de ver o resultado (o Juliet virou conjunto de ajuste)

1. `PasswordAuthentication` (argumento 1) e `KerberosKey` (argumento 1) entraram como destinos de senha.
2. Uma constante que chega ao argumento **por algum caminho** conta, e não só quando todos os caminhos são
   constantes: `if (flag) { senha = "x"; } else { senha = null; }` escondia o segredo.

Resultado depois disso: CWE-259 e CWE-321 foram a 18 de 37 por tipo (falso positivo 0). Os 19 restantes passam o valor
entre classes, campos, coleções e objetos serializados; seguir esses casos exige fluxo de dados e ficou fora.

Total no Juliet: acerto 191 de 284 famílias (67,3%) e falso positivo 34 de 284 (12,0%, todos CWE-327).

## Revisão independente e correções

Um revisor que só leu o código confirmou quatro defeitos, corrigidos com teste: trabalho sem limite na resolução de
constantes (explosão com ramos em cadeia; agora há orçamento de passos por método), falta de guarda de memória para
métodos com quadros enormes, falso positivo em `RSA/ECB/...` (cifra assimétrica não tem modo ECB) e texto do algoritmo
e número de achados sem teto (64 caracteres e 1.000 por classe). Métodos pulados passaram a entrar na contagem de
`SQL_FLOW_SKIPPED`. Os números acima foram repetidos depois das correções e não mudaram (a correção de RSA/ECB tirou
1 achado do Benchmark, sem efeito nas categorias).

## Outras verificações

- SQL inalterado: Benchmark 0,425 (acerto 53,3%, falso positivo 10,8%) e Juliet CWE-89 0,745 (falso positivo 0,0%).
- O valor de um segredo nunca sai do analisador: só o comprimento (`constantLength`) e `valueRedacted`. Um teste procura
  o valor no JSON, no Markdown, nos achados e nos diagnósticos.

## Código real, rótulos às cegas (primeira leitura)

Security Shepherd (186 classes) e WebGoat atual (392 classes), compilados por inteiro porque os JARs antigos só traziam as
classes de SQL. Um agente que só leu o fonte (sem ver o NEXUS) listou cada ocorrência de `getInstance` de criptografia,
`Random`, segredo constante e `setSecure` e rotulou `VULN`, `SAFE` ou `UNCLEAR`: 27 linhas no Shepherd e 39 no WebGoat.
Esses fontes já tinham sido usados para ajustar o SQL, mas não os detectores novos. Script `scripts/security_real_eval.py`.

| Conjunto | Acerto (VULN achado) | Falso positivo (SAFE achado) | UNCLEAR |
|---|---|---|---|
| Security Shepherd | 2 de 5 | 0 de 19 | 3 (cookies) |
| WebGoat atual | 7 de 20 | 4 de 19 | 0 |
| Os dois | 9 de 25 (36%) | 4 de 38 (10,5%) | 3 |

Por família no WebGoat: `WEAK_RANDOM` 6 de 6 vulneráveis e 4 falsos positivos (sorteio de palavra da lição, portão de
probabilidade); `WEAK_CRYPTO` 1 de 4; `HARDCODED_SECRET` 0 de 9; `INSECURE_COOKIE` 0 de 1.

Correção do pontuador depois de ver o resultado (declarada): o rotulador escreveu `(static init)` e `(constant)` onde o
bytecode tem `<clinit>`; sem tratar isso, 4 vulneráveis de `Random` apareciam como perdidos. Um achado do NEXUS não tem
linha rotulada (`Random` num lambda de `InsecureHmacValidator`): é falso positivo ou ocorrência que o rotulador omitiu.

O que explica o que faltou:
- **Segredo fixo (0 de 9 no WebGoat):** as constantes são comparadas com a entrada, guardam a chave de assinatura de JWT
  (`signWith`) ou ficam em campos e interfaces. Nenhum desses é destino coberto (só `SecretKeySpec`, `PBEKeySpec`,
  `KeyStore.load`, `DriverManager`, `PasswordAuthentication` e `KerberosKey`), e não há fluxo entre métodos.
- **Criptografia (3 de 4 perdidos no WebGoat, 3 no Shepherd):** SHA-256 sem sal e com sal fixo para guardar senha, MD5
  escrito à mão sem `getInstance`, e AES/CBC com IV zerado. O algoritmo é forte; o erro é o uso, que está fora do corte
  (IV fixo e sal previsível estavam listados como fora de escopo).
- **Cookie:** o JWT em cookie nunca chama `setSecure`, também fora do corte; os 3 `UNCLEAR` do Shepherd marcam `Secure`
  só quando a URL é https.
- **`java.util.Random`:** todos os usos de segurança foram achados, e os falsos positivos são exatamente o limite que o
  achado declara (não se sabe se o número protege algo).

Limites do rotulador: um agente, uma leitura, sem segunda opinião; no WebGoat não leu `MD5.java` nem os JWT que não
apareceram nas buscas; deixou de fora `IDORLogin`, `VerboseErrorTask` e `NoOpPasswordEncoder` por julgamento.
Rótulo de teste didático segue o que o código faz, não a intenção da lição. Os dois conjuntos passam a ser de ajuste.

## Segunda rodada: chave de token e cookie sem `setSecure` (ajuste sobre os conjuntos reais)

Pedida pela leitura acima. Mudanças, todas feitas **depois de ver** o Juliet, o Shepherd e o WebGoat, que portanto são de ajuste:

1. Destinos de segredo de biblioteca de token: `JwtBuilder.signWith(algoritmo, chave)`, `JwtParser` e
   `JwtParserBuilder.setSigningKey`, `Keys.hmacShaKeyFor` e `Algorithm.HMAC256/384/512` (auth0).
2. Cookie sem `setSecure`: `HttpServletResponse.addCookie` num método onde nenhum `Cookie.setSecure` é chamado.
   Refinamentos, ambos ditados pelos falsos positivos vistos: só vale se o cookie foi criado com `new` no próprio método
   (cookie vindo de outro método pode ter sido configurado lá) e só se algum cookie do método tem valor que não é a
   constante vazia (cookie de valor vazio é a forma de apagar um cookie).

Resultado (os controles não mudam):

| Conjunto | Antes | Depois |
|---|---|---|
| Benchmark `securecookie` | 36 de 36, FP 0 de 31 | igual |
| Benchmark `crypto`, `hash`, `weakrand`; SQL 0,425 | iguais | iguais |
| Juliet CWE-614 | 0 de 17 | 16 de 17, FP 0 |
| Juliet total | 191 de 284 (67,3%), FP 12,0% | 207 de 284 (72,9%), FP 12,0% |
| Juliet SQL | 0,745 | 0,745 |
| Shepherd | 2 de 5, FP 0 de 19 | 2 de 5, FP 0 de 19 |
| WebGoat | 7 de 20, FP 4 de 19 | 10 de 20, FP 5 de 19 |

No WebGoat, `HARDCODED_SECRET` foi de 0 para 2 de 9 (chave de assinatura de `JWTRefreshEndpoint`) e `INSECURE_COOKIE`
de 0 para 1 de 1. Os 5 falsos positivos são 4 sorteios de `Random` sem uso de segurança e 1 cookie de valor vazio
(`JWTVotesEndpoint.login`) que fica no mesmo método de um cookie com credencial: a regra é por método e não separa os dois. A versão do cookie sem o refinamento de "criado aqui" dava 2
falsos positivos a mais no Shepherd (`SamlRequestStore`, cookie montado por um método auxiliar que já chama `setSecure`).
Correção do pontuador, declarada: linha rotulada `(constant)` ou `(static init)` casa com qualquer achado da mesma família
na classe.

O que continua fora: segredo comparado com a entrada (`"admin".equals(senha)`) e segredo em campo ou interface, que só
uma heurística por nome de variável acharia (excluída pelo ADR 0021); `setSecure` chamado em outro método.
Falta ainda um conjunto **nunca visto** para repetir a medida de forma independente.

## Conjunto nunca visto: java-sec-code (medida independente)

`JoyChou93/java-sec-code` (commit `4711f4e`, Spring Boot de ensino, 80 fontes, 87 classes), compilado com as dependências baixadas
por `dependency:copy-dependencies` e Lombok 1.18.48 como processador (o 1.18.20 do projeto não roda no JDK 21). Os detectores
e os pontuadores **não foram ajustados** com este código: é a medida independente da segunda rodada. Um agente que só leu
o fonte rotulou 24 ocorrências (`VULN`, `SAFE`, `UNCLEAR`) sem ver o NEXUS.

Pontuação **estrita**, por classe e método (o fallback de linha "(static init)" do pontuador, que dá crédito por qualquer achado
da classe, inflaria o resultado: aqui 2 achados dariam 4 acertos). Resultado: 2 de 10 vulneráveis achados, 4 falsos positivos
em 12 casos seguros, 1 `UNCLEAR` achado e 1 sem achado.

| Família | Linhas | Resultado |
|---|---|---|
| `WEAK_CRYPTO` | 1 `SAFE` (Shiro `AesCipherService`) | sem `getInstance`; nada a achar, 0 falso positivo |
| `WEAK_RANDOM` | 1 `UNCLEAR` (UUID por tempo) | sem `Random`; 0 achado |
| `HARDCODED_SECRET` | 10 `VULN`, 5 `SAFE` | 2 de 10 (os dois métodos que chamam `Algorithm.HMAC256("...")`), 0 de 5 seguros |
| `INSECURE_COOKIE` | 6 `SAFE`, 1 `UNCLEAR` | 5 achados: 4 falsos positivos e o `UNCLEAR`; nenhuma linha `VULN` |

O que explica:
- **Segredo fixo (2 de 10):** o segredo está num campo estático lido depois (`JwtUtils`, `Shiro`): `jjwt` e a chave AES
  do Shiro dependem de fluxo de campo, que o scanner não segue; e `WebSecurityConfig` usa `.password("...")` do Spring Security,
  que não é destino cadastrado. Os dois métodos achados passam o literal direto a `HMAC256`.
- **Cookie (4 falsos positivos):** dois apagam cookie com valor `null` e `maxAge 0` (o refinamento só reconhece a constante vazia),
  e dois levam um parâmetro de demonstração de XSS e de CRLF, o que é julgamento de finalidade que o detector não faz.
- **Nada a achar em criptografia e aleatoriedade:** este projeto não usa `getInstance` nem `Random`; sem falso positivo.

Melhorias que a medida sugere, **não aplicadas** para manter o conjunto independente: tratar `null` como cookie sem valor,
cadastrar `UserDetailsBuilder.password` e afins, e seguir constante de campo estático até o destino (o mesmo mecanismo do SQL
por campos, ADR 0016). Qualquer uma delas faz do `java-sec-code` um conjunto de ajuste.

## Limites

- Só vê constante no próprio método (literal, `getBytes`/`toCharArray` de literal, variável local); não segue campo,
  parâmetro, retorno de outro método, arquivo de propriedades nem variável de ambiente.
- `WEAK_RANDOM_CANDIDATE` não sabe se o número protege algo. No Benchmark todo uso de `java.util.Random` é rotulado
  como vulnerável; em código real isso tende a gerar falsos positivos e só a medição em código real mostrará quantos.
- Cookie sem chamada a `setSecure`, `TrustManager` e `HostnameVerifier` permissivos, tamanho de chave, IV fixo e sal
  previsível não são cobertos.
- A medição em código real é pequena (65 linhas rotuladas por um só leitor): os números dizem onde o corte falha, não
  uma taxa estável.
