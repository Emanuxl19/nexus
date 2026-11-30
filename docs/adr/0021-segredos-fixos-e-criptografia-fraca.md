# 0021. Segredos fixos e criptografia fraca

Data: 29/11/2026. Estado: aceita para o primeiro corte; A05 medido em `docs/AVALIACAO_CRIPTO.md`. Segue o roteiro do ADR 0020.

## Contexto

O NEXUS só aponta SQL Injection candidata. A pergunta seguinte foi se ele acharia vazamento de dados. Parte do que
leva a vazamento não precisa de fluxo de dados: chave ou senha escrita no código, algoritmo quebrado, número
aleatório previsível e cookie sem `Secure`. São observações de bytecode sobre constantes e chamadas conhecidas.

## Decisão (primeiro corte)

Quatro detectores, todos de evidência de bytecode, status `INFERRED`, com limitações escritas no próprio achado:

| Achado | O que reconhece | Limite declarado |
|---|---|---|
| `WEAK_CRYPTO_CANDIDATE` | argumento constante de `Cipher`, `MessageDigest`, `Mac`, `KeyGenerator`, `SecretKeyFactory` e `KeyPairGenerator` `.getInstance` com algoritmo ou transformação fraca: DES, DESede, RC2, RC4, ARCFOUR, Blowfish, MD2, MD4, MD5, SHA-1, e modo ECB (inclusive `AES` sem modo, que vale ECB) | algoritmo lido de configuração ou calculado não é visto; o uso (senha, integridade, cache) não é conhecido |
| `WEAK_RANDOM_CANDIDATE` | uso de `java.util.Random`, `Math.random` e `ThreadLocalRandom` | não se sabe se o valor é usado para segurança: é candidato, com falsos positivos esperados em código que só sorteia |
| `HARDCODED_SECRET_CANDIDATE` | valor constante (texto, `byte[]` literal ou `getBytes` de texto) passado a `SecretKeySpec`, `PBEKeySpec`, `KeyStore.load` e `DriverManager.getConnection(url, usuário, senha)`, e a métodos `setPassword` conhecidos | constante vinda de arquivo ou de variável de ambiente não é vista; o valor é **sempre redigido** no relatório |
| `INSECURE_COOKIE_CANDIDATE` | `Cookie.setSecure(false)` com constante falsa | cookie que nunca chama `setSecure` não é apontado neste corte |

Os achados reutilizam o modelo de evidência existente (classe, método, ordinal da instrução, linha). Nenhum deles diz
que há vulnerabilidade, só que existe o padrão no bytecode.

## Fora de escopo do primeiro corte

Cookie sem chamada a `setSecure`, `TrustManager` e `HostnameVerifier` permissivos, tamanho de chave, IV fixo, sal
previsível (Juliet CWE-759/760), e heurísticas por nome de variável (`password`, `secret`). Cada um entra depois, com
rótulos próprios.

## Dados para medir (nenhum rótulo é meu)

| Conjunto | Origem | Categoria | Casos |
|---|---|---|---|
| OWASP Benchmark 1.2 | gabarito oficial `expectedresults-1.2.csv` | `crypto` (130 reais de 246), `hash` (129 de 236), `weakrand` (218 de 493), `securecookie` | já compilado |
| Juliet Java 1.3 | por construção (`bad` e `good*`) | CWE-259 (182 arquivos) e 321 (62): segredo fixo; 327 (36): criptografia quebrada; 328 (53): hash reversível; 338 (36): PRNG fraco; 614 (19): cookie sem `Secure` | compilado, 436 fontes |
| Código real | Security Shepherd e WebGoat atual, rotulados por um agente que só lê o fonte | os quatro achados | a rotular |

O Benchmark e o Juliet têm gabarito próprio, então a primeira rodada de medição é independente do desenho dos
detectores. Qualquer ajuste feito depois de ver o resultado fica declarado, e os conjuntos usados passam a ser de ajuste.

## Critérios de aceite

| ID | Critério | Verificação |
|---|---|---|
| A01 | Cada detector acusa o padrão em bytecode gerado e não acusa a variante segura | testes com bytecode gerado |
| A02 | O valor do segredo nunca aparece no relatório (JSON, Markdown, diagnósticos) | teste que procura o valor |
| A03 | Algoritmo não constante não gera achado de `WEAK_CRYPTO_CANDIDATE` | teste |
| A04 | Medição no Benchmark e no Juliet publicada com acerto, falso positivo e o que foi ajustado | `docs/AVALIACAO_CRIPTO.md` |
| A05 | Medição em código real, rotulado às cegas, publicada com os limites do rotulador | idem |
| A06 | O resultado sem esses detectores nas demais análises não muda (Benchmark SQL 0,425, Juliet SQL 0,745) | rodadas |
| A07 | Esteira: revisão independente de leitura, PIT e gate | execução |

## Resultado do primeiro corte (29/11/2026)

Implementado e medido em `docs/AVALIACAO_CRIPTO.md`. Dois ajustes depois da primeira leitura, ambos declarados lá:
`PasswordAuthentication` e `KerberosKey` como destinos de senha, e constante por algum caminho (não só por todos).
A03 e A06 verificados; A02 por teste que procura o valor em JSON, Markdown, achados e diagnósticos; A07 com revisão
independente (quatro defeitos corrigidos). A05: código real rotulado às cegas, 9 de 25 vulneráveis e 4 falsos positivos em 38 casos seguros; ver os limites no documento.

Segunda rodada (29/11/2026, ver `docs/AVALIACAO_CRIPTO.md`): destinos de chave de token e `addCookie` sem `setSecure` no método
entram na cobertura, e a linha "Cookie sem chamada a `setSecure`" deixa de estar fora do corte. Continuam fora: segredo
comparado com a entrada, segredo em campo e `setSecure` em outro método.
