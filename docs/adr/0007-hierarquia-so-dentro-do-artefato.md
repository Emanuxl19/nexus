# 0007. A busca na hierarquia de tipos só responde com o que está no artefato

Data: 27/11/2026. Estado: aceita.

## Contexto

Em `this.inherited()` o `javac` grava como dono a subclasse, não a classe que declara o método. Na v0.1 toda
chamada assim saía como `UNRESOLVED`, mesmo com a superclasse no mesmo JAR. Subir a hierarquia resolve o caso, mas
abre a porta para afirmar o que o artefato não mostra: a superclasse pode estar em uma biblioteca que não foi
lida, e class files hostis podem declarar ciclos ou hierarquias enormes.

## Decisão

- Quando o dono não declara o método, `TypeHierarchy` procura a declaração herdada na ordem da resolução de métodos
  da JVM: superclasses, depois superinterfaces. O resultado é `DECLARED_ON_SUPERTYPE`, com a classe que declara em
  `declaringClass` e `targetEntry`. O tipo da aresta continua sendo o do opcode.
- A busca só responde quando o artefato basta para ter certeza:
  - superclasse fora do artefato (que não seja `java.lang.Object`) encerra a busca sem alvo, porque ela pode
    declarar o método e teria precedência sobre qualquer interface;
  - métodos de `java.lang.Object` nunca são atribuídos a uma interface que os redeclara;
  - supertipo definido mais de uma vez, ou interfaces sem relação entre si que declaram o mesmo método, dão
    `AMBIGUOUS_SUPERTYPE`; entre interfaces relacionadas vale a mais específica.
- Não são herdados: métodos privados, construtores, métodos estáticos de interface e métodos de pacote vistos de
  outro pacote.
- No máximo 256 supertipos por dono. Passando disso a referência fica `UNRESOLVED` e o diagnóstico
  `HIERARCHY_SEARCH_LIMITED` (ERROR) marca o resultado como parcial. Ciclos encerram a busca sem alvo.
- O `schemaVersion` subiu para 1.1: dois valores novos de `resolution` e o campo `target.declaringClass`.

## Consequências

- Método herdado de classe do JDK ou de biblioteca não incluída continua `UNRESOLVED`. Com `--include-libs` mais
  hierarquias ficam completas e mais chamadas são resolvidas.
- `DECLARED_ON_SUPERTYPE` aponta uma declaração, não o método que roda: uma subclasse pode sobrescrevê-lo. As
  sobrescritas continuam fora do grafo.
- A escolha entre interfaces é mais conservadora que a da JVM, que em alguns casos escolhe uma arbitrariamente; o
  NEXUS prefere dizer que é ambíguo.
- Quem consome o JSON e trata `resolution` como lista fechada precisa aceitar os dois valores novos.
