# 0008. Anotação composta só é resolvida quando não usa `@AliasFor`

Data: 27/11/2026. Estado: aceita.

## Contexto

No Spring, uma anotação própria anotada com `@RequestMapping` (ou um atalho como `@GetMapping`) funciona como
mapeamento. No class file do controlador só aparece a anotação própria; o mapeamento está no class file dela. A
v0.1 apenas diagnosticava o caso. Atributos da anotação própria marcados com `@AliasFor` sobrescrevem atributos do
mapeamento, e o valor pode vir do uso ou do valor padrão do atributo, que o parser não lê (`AnnotationDefault`).

## Decisão

- Uma anotação composta contribui o mapeamento que carrega quando: está no artefato, carrega exatamente um
  mapeamento conhecido e nenhum atributo dela tem `@AliasFor`. Só nesse caso o mapeamento é igual em todos os usos.
- O endpoint resultante tem status `INFERRED`, a chave `viaAnnotations` com as anotações compostas envolvidas e uma
  limitação própria. `viaAnnotations` só existe quando houve composição, para os IDs dos demais endpoints não
  mudarem.
- Com `@AliasFor`, ou com mais de um mapeamento na anotação composta, permanece `COMPOSED_MAPPING_UNSUPPORTED` e o
  elemento não gera endpoint. No nível de tipo, nenhum método do tipo gera endpoint.
- Só um nível de composição é seguido.

## Consequências

- Anotações compostas com `@AliasFor`, que são as mais comuns quando o caminho varia por uso, continuam sem
  endpoint. Resolver isso exige ler `AnnotationDefault` e aplicar as regras de alias do Spring.
- Um endpoint `INFERRED` depende de o Spring tratar a meta-anotação como o NEXUS supõe; a limitação no achado diz
  isso.
- Anotação composta definida fora do artefato não é vista, porque o tipo dela não foi lido.
