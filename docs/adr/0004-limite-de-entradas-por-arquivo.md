# 0004. O limite de entradas vale por arquivo, não para a soma

Data: 27/11/2026. Estado: aceita.

## Contexto

O limite padrão é de 25.000 entradas. Até esta decisão ele somava as entradas do arquivo externo com as de todas as
bibliotecas aninhadas, mesmo quando as bibliotecas não eram analisadas. Um Spring Boot comum, com 150 bibliotecas de
300 entradas, soma 45 mil e saía sempre como parcial com os limites padrão. A revisão independente apontou o problema.

## Decisão

O limite passou a valer para cada arquivo separadamente. Se o arquivo externo estoura, a leitura para com
`LIMIT_ENTRIES`. Se uma biblioteca aninhada estoura, só ela é cortada, com `LIMIT_ENTRIES` no caminho dela, e a leitura
do arquivo externo continua.

## Consequências

- Não existe mais um teto próprio para a soma de entradas. Ela fica contida pelo limite de bytes descompactados
  acumulados e pelo orçamento de tempo, porque toda biblioteca aninhada é lida inteira pelo contador de bytes antes de
  ser aberta.
- Uma biblioteca cortada aparece no relatório como inspecionada, com a contagem de classes parcial. O diagnóstico é o
  que indica o corte.
- `--max-entries` mudou de significado em relação à primeira versão do código; a ajuda da CLI e o README foram
  atualizados.
