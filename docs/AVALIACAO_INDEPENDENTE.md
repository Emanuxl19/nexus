# Medida independente em quatro projetos nunca vistos (30/11/2026)

Objetivo: saber o que o NEXUS faz em código que **não foi usado para ajustá-lo**, e quanto ruído gera em código comum. Até aqui
todo conjunto com rótulo (Benchmark, Juliet, Security Shepherd, WebGoat, `java-sec-code`) já tinha servido para ajustar ao menos
uma família, e todos eram aplicações vulneráveis de propósito.

## Os projetos

| Projeto | O que é | Classes | Fonte |
|---|---|---|---|
| `dvja` (`597ece1`) | aplicação Struts vulnerável de propósito | 21 | `appsecco/dvja` |
| `spring-petclinic` (`6b2ad3e`) | aplicação de exemplo comum do Spring | 25 | `spring-projects/spring-petclinic` |
| `jpetstore-6` (`20055b5`) | aplicação de exemplo comum do MyBatis | 26 | `mybatis/jpetstore-6` |
| `kafdrop` (`77d016f`) | interface web comum para Kafka | 87 | `obsidiandynamics/kafdrop` |

Tratados só como dados: dependências por `dependency:copy-dependencies`, compilação com `-proc:none` (o `kafdrop` com Lombok
1.18.48 e `--enable-preview`, porque usa `_` como variável), nada do projeto foi executado. Um agente que só leu o fonte, sem ver o
NEXUS, rotulou as oito famílias (SQL, caminho, SSRF, comando, criptografia, aleatoriedade, segredo, cookie). Nenhum detector nem
pontuador foi ajustado com estes projetos antes da medição.

## Resultado

| Projeto | Rótulos | O NEXUS acusou | Resultado |
|---|---|---|---|
| `dvja` | 5 vulneráveis (2 SQL, 1 comando, 2 MD5), 3 seguros | 0 | **0 de 5 vulneráveis**; os 3 seguros ficaram sem achado |
| `spring-petclinic` | 1 seguro (consulta constante) | 0 | correto |
| `jpetstore-6` | nenhuma ocorrência no código Java | 0 | correto |
| `kafdrop` | 12 de caminho, todas seguras | 1 (`PATH`, em uma lambda de `Kafdrop`) | 1 falso positivo em 12 |

Em código comum (os três últimos, 138 classes): **1 achado no total e ele é falso positivo** (um caminho lido de configuração do
operador). Não há ruído para reclamar. Em código vulnerável de propósito e dirigido por framework (`dvja`): **0 de 5**.

## Por que o `dvja` deu 0 de 5

Lendo o fonte, as três causas:

1. **Campo preenchido pelo framework.** Em uma ação do Struts, `address` e `searchQuery` são campos preenchidos por um método
   `setAddress`/`setSearchQuery` chamado pelo framework, por reflexão. O motor só considera externo o campo escrito, na própria
   classe, a partir de uma leitura de entrada; um campo escrito a partir do parâmetro de um `set` conta como "escrito por quem
   chama", que ninguém no artefato chama. Isso perde as duas injeções de SQL (`ProductService.findContainingName`,
   `UserService.findByLoginUnsafe`, cujos chamadores recebem o valor de uma propriedade da ação) e a de comando (`PingAction`,
   `Runtime.exec` com a propriedade `address`).
2. **Biblioteca de resumo de texto.** O MD5 de `UserService` vem de `org.springframework.util.DigestUtils.md5DigestAsHex`, e o
   detector só conhece `getInstance` do JDK. Uma chamada de biblioteca que já traz o algoritmo no nome (`md5DigestAsHex`,
   `DigestUtils.md5Hex`, `sha1Hex`) não é reconhecida.
3. **Cobertura de rótulo, não de motor:** o `dvja` tem 21 classes e 5 casos vulneráveis; a faixa de confiança é muito larga.

## O que isso diz e o que não diz

- Diz que, em código comum, o ruído é baixo (1 falso positivo em 138 classes), e que em código dirigido por framework o NEXUS
  hoje deixa passar o que vem de campos preenchidos pelo framework e as bibliotecas de resumo de texto.
- Não diz uma taxa de acerto: são 5 casos, de um projeto. Não diz que o ruído seja baixo em geral: o `petclinic` e o `jpetstore`
  quase não têm ocorrência das oito famílias; o `kafdrop`, com 12 caminhos, é o único com volume.
- Todos os quatro conjuntos passam a ser de ajuste para qualquer melhoria que se faça a partir daqui.

## Melhorias que a medida sugere (não aplicadas)

- Reconhecer as funções de resumo de texto de bibliotecas (`DigestUtils` do Spring e do commons-codec, `md5`, `sha1`).
- Tratar como entrada o campo `String` de uma classe que é alvo de ligação de requisição (ação do Struts, objeto de formulário do
  Spring, `@RequestBody`), preenchido por `set`. É o ponto de maior efeito e de maior risco de falso positivo: um `set` comum de
  objeto de domínio, chamado com constantes, não é entrada.

## Depois das correções (ADR 0025)

As duas melhorias sugeridas acima foram feitas (propriedades preenchidas pelo framework como entrada e funções de resumo de
texto de biblioteca). **O `dvja` passa a ser conjunto de ajuste**: o resultado dele abaixo não é mais uma medida independente.

| Projeto | Antes | Depois |
|---|---|---|
| `dvja` | 0 de 5 vulneráveis, 0 falso positivo | 5 de 5 (2 MD5, 2 SQL e 1 comando), 0 falso positivo em 3 seguros |
| `spring-petclinic` | 0 achado | 0 achado |
| `jpetstore-6` | 0 achado | 0 achado |
| `kafdrop` | 1 achado (falso positivo) | 1 achado (o mesmo) |
| Todos os conjuntos de antes (Benchmark, Juliet, Shepherd, WebGoat, `java-sec-code`) | — | idênticos (`measure-all.sh`) |

A parte do `dvja` que não vem de biblioteca (SQL e comando) só aparece porque `ProductAction` e `PingAction` herdam de
`BaseController`, que herda de `ActionSupport`; a ligação é seguida pela hierarquia do próprio artefato, e os getters
(`getAddress()`, `getLogin()`) passam a devolver entrada. Os 2 de SQL e o de comando aparecem pela propriedade; os 2 de MD5, pela biblioteca.

O que a medida **não** mostra: se a regra gera ruído em aplicação Struts comum, porque o `dvja` é o único projeto Struts do conjunto e
é vulnerável de propósito. Os três projetos comuns não usam Struts, então não exercitam a regra nova; ficam como controle de que
nada mudou fora dela. Por isso o próximo passo útil é um projeto Struts comum, não vulnerável por construção.

## Controle da regra de propriedades: 12 exemplos oficiais do Struts 2 (01/12/2026)

Para saber se a regra do ADR 0025 gera ruído em aplicação Struts comum, usei os exemplos do `apache/struts-examples` (commit `ce03581`):
`mailreader2`, `json-customize`, `crud`, `exclude-parameters`, `preparable-interface`, `shiro-basic`, `spring-struts`,
`exception-handling`, `debugging-struts`, `form-xml-validation`, `bean-validation` e `annotations` (87 classes). São aplicações de ensino
comuns, não vulneráveis de propósito. Mesmo procedimento: dependências por `dependency:copy-dependencies`, compilação com
`--release 17 -proc:none`, nada executado, rótulos de um agente que só leu o fonte, sem ajuste depois.

| | Rótulos | O NEXUS acusou |
|---|---|---|
| 12 módulos Struts | 7 caminhos seguros (`mailreader2`, caminho de configuração do servidor), 2 segredos `UNCLEAR` (senha literal em um bean de demonstração JSON, não usada como credencial) | **0** |

Resultado: **0 achados, 0 falsos positivos** nos 12 módulos. O controle que faltava passa, mas é fraco, e é preciso dizer por quê: o leitor
encontrou só 9 ocorrências das oito famílias em 87 classes. Esses exemplos quase não têm destino perigoso (não há SQL, comando, requisição,
criptografia nem cookie), então a regra de propriedades quase não teve onde ser exercitada: nenhuma propriedade preenchida pelo framework
chega a um destino. O que o controle mostra é que a regra **não inventa** achado quando não há destino; não mostra o que ela faz quando há
um destino alcançado por uma propriedade que o programa valida.
