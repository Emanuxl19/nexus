# 0002. Records copiam as coleções que recebem, em vez de suprimir o alerta

Data: 26/11/2026. Estado: aceita.

## Contexto

Ao ligar o SpotBugs, 68 achados `EI_EXPOSE_REP` apontaram que os records do modelo guardavam a lista, o mapa ou o array
que recebiam. Um `record` só impede trocar a referência do campo; quem ainda tem a coleção original altera o conteúdo.
O resultado da análise é identificado por hash e precisa ser estável depois de montado. A alternativa era um arquivo de
exclusões do SpotBugs para esse padrão.

## Decisão

Cada um dos 13 records com coleção tem um construtor compacto que copia e expõe a cópia como somente leitura. Os
mapas de manifest são `SortedMap` copiados com `new TreeMap<>(mapa)`, que mantém o comparador que ignora maiúsculas.
`ClassEntry` clona o array de bytes na entrada e na leitura. Os mapas de valores de `AnnotationInfo` e `Finding`
copiam também as listas e os mapas aninhados (`Snapshots`). Nenhuma supressão foi adicionada.

## Consequências

- Cada construção de record copia suas coleções. O custo é linear no tamanho e ocorre uma vez por objeto.
- `ClassEntry.bytes()` devolve uma cópia a cada chamada; quem precisa do array várias vezes deve guardá-lo.
- O `unmodifiableMap` dos mapas de valores fica no construtor do record, não dentro de `Snapshots`, porque o SpotBugs
  não enxerga a proteção quando ela está em um método auxiliar.
- Um record novo com coleção precisa do mesmo construtor e de uma linha em `ImmutabilityTest`.
