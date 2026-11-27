# 0003. Limites de cobertura e de mutação só sobem

Data: 26/11/2026. Estado: aceita.

## Contexto

Um limite de cobertura fixo e folgado (por exemplo 80%) deixa a cobertura cair até ele sem ninguém notar. Um limite
ambicioso definido de antemão (por exemplo 95% desde o primeiro dia) quebra o build antes de haver testes e convida a
escrever teste só para cumprir o número.

## Decisão

Os limites ficam em propriedades do `pom.xml` (`coverage.line.minimum`, `coverage.branch.minimum`) e no
`mutationThreshold` do perfil `mutation`. Cada um é fixado no inteiro logo abaixo do valor medido e é elevado quando a
medição sobe. Não é reduzido. A medição conta só os testes unitários; os de integração rodam o JAR em outro processo.

## Consequências

- A folga é pequena de propósito: com menos de um ponto de margem em branches, um `if` novo sem teste derruba o build.
- Remover código bem coberto pode baixar a porcentagem e quebrar o build sem que nada tenha piorado. Nesse caso a
  saída é acrescentar teste no que sobrou, não baixar o limite.
- O número não diz se os testes conferem alguma coisa. Por isso existe o PIT ao lado (registro 0006).
