# 0009. `@AliasFor` explícito é aplicado; sobrescrita por nome não

Data: 27/11/2026. Estado: aceita. Estende o [0008](0008-anotacao-composta-so-sem-aliasfor.md).

## Contexto

O 0008 resolvia anotações compostas só quando nenhum atributo usava `@AliasFor`, o que deixava de fora o caso mais
comum. Ele também tratava todo atributo sem `@AliasFor` como irrelevante. Isso estava incompleto: no Spring 5 e 6
um atributo com o mesmo nome de um atributo da meta-anotação (exceto `value`) a sobrescreve por convenção. O
próprio Spring avisa que o recurso é obsoleto e anunciou a remoção, primeiro para a 6.2 e depois para a 7.0; não
foi confirmado em fonte oficial se a 7.0 removeu. O artefato não diz com que versão vai rodar.

## Decisão

- O parser lê o atributo `AnnotationDefault`; o valor fica em `MethodInfo.annotationDefault`, no mesmo formato dos
  valores de anotação, e não é exportado.
- Um atributo com `@AliasFor(annotation = X.class, ...)`, em que `X` é o mapeamento carregado ou `@RequestMapping`,
  sobrescreve o atributo alvo com o valor do uso ou, na falta dele, com o padrão. Alvos aceitos: `value`, `path`,
  `params`, `headers`, `consumes`, `produces` e, quando o carregado é `@RequestMapping`, `method`. O alvo `name` é
  ignorado, porque não muda o que é reportado.
- Vários atributos com o mesmo alvo: decide o que foi informado no uso; se nenhum foi, decidem os padrões. No
  grupo que decide, os valores têm de ser iguais.
- Geram `COMPOSED_MAPPING_UNSUPPORTED`, sem endpoint: `@AliasFor` sem `annotation` ou para outra anotação, alvo
  não aceito, atributo sem valor e sem padrão, valores diferentes para o mesmo alvo, e atributo chamado `path`,
  `method`, `params`, `headers`, `consumes` ou `produces` sem `@AliasFor`.
- O conflito entre o valor aplicado e o `value` ou `path` já escrito no mapeamento carregado cai na regra
  existente `MAPPING_ALIAS_CONFLICT`.

## Consequências

- Anotações compostas que dependem da convenção de nome deixam de gerar endpoint, inclusive as que a etapa
  anterior resolvia ignorando o atributo. É uma regressão de cobertura deliberada em troca de não reportar caminho
  possivelmente errado.
- Alias entre atributos da própria anotação e cadeias de alias com mais de um nível continuam sem resolução.
- `MethodInfo` tem um componente a mais; um construtor secundário mantém a forma antiga para métodos comuns.
- Um `AnnotationDefault` sem valor é class file inválido e a classe é recusada com `CLASS_PARSE_FAILED`.
