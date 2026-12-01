# 0025. Propriedades ligadas pelo framework e resumos de texto de biblioteca

Data: 30/11/2026. Estado: aceita; medição em `docs/AVALIACAO_INDEPENDENTE.md`. Segue o ADR 0024.

## Contexto

A medida independente em quatro projetos nunca vistos (`docs/AVALIACAO_INDEPENDENTE.md`) deu 0 de 5 vulneráveis no `dvja` e
quase nenhum ruído em código comum. As causas, lendo o fonte:

1. Numa ação do Struts 2, `address` e `searchQuery` são campos preenchidos pelo framework chamando `setAddress` e
   `setSearchQuery`. O motor trata campo escrito a partir do parâmetro de um `set` como "escrito por quem chama", e ninguém no
   artefato chama o `set`. Isso derrubou duas injeções de SQL e uma de comando.
2. O MD5 vem de `org.springframework.util.DigestUtils.md5DigestAsHex`. O detector só conhece `getInstance` do JDK.

## Decisão

**A. Propriedade ligada pelo framework é entrada.** Uma classe do artefato é *ligada à requisição* quando sua cadeia de
superclasses e interfaces, seguida pelas classes do próprio artefato, chega a uma destas raízes de ligação do Struts:

| Raiz | Quem a usa |
|---|---|
| `com.opensymphony.xwork2.ActionSupport` e `com.opensymphony.xwork2.Action` | ações do Struts 2 |
| `org.apache.struts.action.ActionForm` | formulários do Struts 1 |

Numa classe ligada à requisição, cada campo `String` escrito por um método `setX(String)` da própria classe passa a ser
fonte de entrada (`INPUT_API`, detalhe `framework property Classe.campo`) nos métodos que o leem. O resto continua igual:
em classe que não chega a uma raiz, um `set` não faz o campo virar entrada. A cadeia é calculada uma vez, por
`SqlFlowPass`, com todas as classes do artefato.

**B. Funções de resumo de texto de biblioteca.** Uma chamada a uma destas funções é `WEAK_CRYPTO_CANDIDATE`, sem exigir texto
constante, porque o algoritmo já está no nome: `org.springframework.util.DigestUtils.md5Digest`, `md5DigestAsHex` e
`appendMd5DigestAsHex`; `org.apache.commons.codec.digest.DigestUtils.md2`, `md2Hex`, `md5`, `md5Hex`, `sha`, `shaHex`, `sha1`,
`sha1Hex`; `HmacUtils.hmacMd5` e `hmacMd5Hex`; `com.google.common.hash.Hashing.md5` e `sha1`.

## Fora de escopo

Objetos de formulário e `@RequestBody` do Spring MVC (a ligação depende do parâmetro do método do controlador, não da classe),
JAX-RS, JSF, e campo escrito por outro caminho que `setX(String)` (construtor, método de negócio, reflexão). Um `set` que não
copia o parâmetro (escreve uma constante) conta igual: a regra olha o método e não o valor escrito.

## Como medir sem se enganar

Os quatro projetos novos passam a ser de ajuste por causa desta etapa. A medida de que a regra não estraga o que já estava bom
é o que **não pode mudar**: SQL, caminho, SSRF, comando e crypto em todos os conjuntos de antes. Para saber se o risco de falso
positivo apareceu, os projetos comuns (`spring-petclinic`, `jpetstore-6`, `kafdrop`) devem continuar sem achado novo.

## Critérios de aceite

| ID | Critério | Verificação |
|---|---|---|
| A01 | Campo `String` de classe ligada (direta ou por superclasse do artefato) vira fonte; o mesmo código em classe não ligada, não | testes com bytecode gerado |
| A02 | Cada função de resumo da lista é achada, e uma de resumo forte (`sha256Hex`) não | testes |
| A03 | Nenhum conjunto de antes muda (`measure-all.sh`), e os três projetos comuns seguem sem achado novo | rodadas antes e depois |
| A04 | `dvja`: os achados esperados aparecem (2 SQL, 1 comando, 2 MD5), publicados como números de ajuste | `docs/AVALIACAO_INDEPENDENTE.md` |
| A05 | Esteira: revisão independente de leitura, PIT e gate | execução |

## Resultado (30/11/2026)

A03 cumprido: os conjuntos de antes ficaram idênticos e os três projetos comuns seguem sem achado novo. A04: o `dvja` foi de 0 para 5 de 5 vulneráveis, sem
falso positivo (conjunto de ajuste). Dois ajustes depois da revisão independente de leitura, ambos com teste: só o campo que recebe o parâmetro do setter (`this.x = parâmetro`)
é entrada, e só um método `setX` com letra maiúscula depois de `set` conta como setter; a cadeia de classes ligadas é calculada de forma linear, por fila a partir das raízes.
Funções de resumo: acrescentados `getMd2Digest`, `getMd5Digest`, `getShaDigest` e `getSha1Digest` do commons-codec. Limites que ficam: um campo herdado lido pela subclasse com o dono da
subclasse no bytecode não é visto (o `javac` emite o dono da classe do uso), e objetos de formulário e `@RequestBody` do Spring MVC estão fora.
