# 0014. Poda de ramos impossíveis por constantes inteiras

Data: 28/11/2026. Estado: aceita. Estende o [0012](0012-fluxo-de-dados-sql-dentro-do-metodo.md) e o
[0013](0013-resumos-de-retorno-entre-metodos.md).

## Contexto

Depois dos resumos entre métodos, os falsos positivos no OWASP Benchmark foram de 1,3% para 26,7% (ver
`docs/AVALIACAO_SQLI.md`). A causa típica é uma condição já decidida, como `(7*18) + n > 200` com `n = 106`, em que
o ramo que usa o parâmetro nunca roda.

## Decisão

- Antes da varredura de um método, `ConstantPruner` avalia inteiros constantes com um interpretador do ASM
  (`ICONST`, `BIPUSH`, `SIPUSH`, `LDC` inteiro, `+ - * / %`, negação e `IINC`) e, quando um desvio comparando só
  constantes tem resultado certo, troca o desvio por `POP`s e, se sempre tomado, por `GOTO`. O código inalcançável
  fica sem frame e é ignorado.
- Os índices de instrução das evidências são calculados **antes** da poda, para continuarem apontando para a
  instrução original do arquivo de classe.
- Só inteiros. Valores que chegam por laço (mesclagem de constantes diferentes), divisão por zero e qualquer outro
  tipo mantêm os dois ramos.
- O valor "inteiro qualquer" é uma classe própria, porque `BasicValue.INT_VALUE` é igual a qualquer constante pelo
  `equals` do ASM, o que faria a mesclagem de um laço parecer estável e manteria a constante errada. Um teste de
  laço cobre isso.

## Consequências

- Falsos positivos de 26,7% para 6,0% sem perder acerto (40,8%).
- Não avalia strings, `charAt`, `switch` sobre strings, nem coleções: casos assim continuam como candidatos.
- A poda altera a cópia em memória do método, nunca os bytes do artefato.
