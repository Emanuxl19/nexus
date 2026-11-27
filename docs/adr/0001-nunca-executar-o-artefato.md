# 0001. O artefato analisado nunca é carregado nem executado, e isso é regra de teste

Data: 26/11/2026. Estado: aceita.

## Contexto

O NEXUS analisa JARs e classes de origem possivelmente hostil. A forma mais fácil de inspecionar uma classe em Java é
carregá-la e usar reflexão, mas carregar roda inicializadores estáticos, e um `ClassLoader` sobre um arquivo hostil é
execução de código. A regra "não executar o alvo" estava só na especificação e no `CLAUDE.md`, ou seja, dependia de
quem escreve lembrar dela.

## Decisão

O bytecode é lido apenas com o `ClassReader` do ASM. A proibição virou teste: `ArchitectureTest` falha o build se o
código de produção usar `ClassLoader`, `Class.forName`, `ObjectInputStream`, `ProcessBuilder`, `Runtime`, `java.net`
ou `java.lang.reflect`. A única exceção é `java.lang.reflect.Array`, usada para ler arrays primitivos que o ASM entrega
como valor de anotação; ela não toca em classes do alvo.

## Consequências

- Sem carregar classes não há resolução de hierarquia, de despacho virtual, de proxies nem de injeção de dependência.
  As chamadas são referências simbólicas, e o relatório diz isso.
- Qualquer funcionalidade futura que precise de reflexão sobre o alvo exige um registro novo que substitua este.
- A regra cobre o código do projeto, não as bibliotecas. O ASM, o Jackson e o picocli são confiados.
