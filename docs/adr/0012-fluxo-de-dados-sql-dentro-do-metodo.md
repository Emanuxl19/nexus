# 0012. Detecção de SQL Injection por fluxo de dados dentro do método

Data: 28/11/2026. Estado: aceita.

## Contexto

O roteiro previa "análise de fluxo com SootUp após avaliar dependências". Os indicadores existentes (`JDBC_CALL`,
`SQL_STRING`) dizem onde há acesso a dados, mas não se o texto da consulta vem de entrada não confiável. É o sinal
mais útil para a auditoria de entrega de JAR que o mantenedor escolheu como direção de produto.

## Decisão

- Novo finding `SQL_INJECTION_CANDIDATE`, status `INFERRED`, nunca `VERIFIED`.
- Análise **dentro de um único método**, com `asm-tree` + `asm-analysis` (`SourceInterpreter`, mesma versão do
  ASM já usado, licença BSD). Sem SootUp por enquanto: um framework de análise inteiro para uma regra só seria
  desproporcional; a decisão se reavalia quando houver análise entre métodos.
- Sumidouros (sinks): `Statement.execute*`, `Connection.prepareStatement/prepareCall/nativeSQL`, `JdbcTemplate` e
  `NamedParameterJdbcTemplate`, `EntityManager.createQuery/createNativeQuery`, `Session.create*`. O argumento
  analisado é o primeiro `String` da assinatura.
- Fontes: parâmetros `String`/`Object`/`char` do próprio método e APIs de leitura de entrada
  (`HttpServletRequest.getParameter`, `BufferedReader.readLine`, `Scanner.nextLine`...). Tipos numéricos e
  wrappers não são fonte, porque não carregam texto SQL.
- Propagação seguida: `invokedynamic` de concatenação, `StringBuilder/StringBuffer` (inclusive `append` em
  instruções separadas, de forma insensível ao fluxo), `String.format/concat/valueOf/join...` e varargs.
  Campos, retornos de métodos desconhecidos e coleções **não** geram fonte.
- Só classes de aplicação são varridas; métodos acima de 20.000 instruções ou não analisáveis viram o diagnóstico
  `SQL_FLOW_SKIPPED`, nunca silêncio.
- Fragmentos constantes passam por `SqlText.redact` antes de sair no relatório.

## Consequências

- Falsos negativos conhecidos: fluxo entre métodos (o caso comum de um helper que monta o SQL), campos, coleções,
  reflexão. Falsos positivos possíveis: parâmetro já validado pelo chamador; `append` depois da consulta.
  Ambos estão nas `limitations` de cada finding.
- Próximo passo natural: fluxo entre métodos usando o grafo de chamadas que já existe, medindo precisão e
  revocação contra um conjunto rotulado antes de afirmar qualquer taxa.

## Correções durante a implementação

- `char` só passou a ser seguido depois que os testes mostraram que o bytecode usa `ILOAD`/`ISTORE`.
- Elemento de array (`AALOAD`), campo e retorno de método desconhecido não geram fonte: falsos negativos conhecidos e cobertos por teste.
- A profundidade de busca é limitada (40); ao estourar, o método conta em `SQL_FLOW_SKIPPED` em vez de calar.
