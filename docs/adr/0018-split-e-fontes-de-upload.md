# 0018. `String.split` e fontes de upload

Data: 29/11/2026. Estado: aceita. Estende o [0012](0012-fluxo-de-dados-sql-dentro-do-metodo.md).

## Contexto

Dos 6 casos vulneráveis do WebGoat sem achado (ver `docs/AVALIACAO_SQLI.md`), três passavam o valor por
`String.split(";")` antes de usar um elemento do array, e dois usavam o nome de um arquivo enviado
(`FileItem.getName()`). Lendo o código dos dois casos: `split` não era seguido (devolve array) e `FileItem` não
estava na lista de entradas. No Juliet, 468 arquivos usam `data.split("-")` do mesmo modo.

## Decisão

- `String.split` passa a ser leitura de contêiner: o array devolvido herda a origem do receptor, e o elemento lido
  por índice também. Só o receptor conta; a expressão regular não entra como fragmento da consulta.
- Novas fontes de entrada: `FileItem` (`getName`, `getString`, `getFieldName`) e `FileItemStream`
  (`getName`, `getFieldName`) do Commons FileUpload, `MultipartFile` (`getOriginalFilename`, `getName`) do Spring e
  `Part` (`getSubmittedFileName`, `getHeader`) do Servlet, em `javax` e `jakarta`.

## Consequências

- Juliet: acerto de 59,6% para 74,5% (1.324 → 1.655 de 2.220), falsos positivos 0,0%. OWASP Benchmark inalterado
  (0,425). WebGoat com container: 11 → 16 de 17.
- O Juliet corrobora o `split` por fora do WebGoat; as fontes de upload só têm o WebGoat como evidência, e os testes
  geram o bytecode à mão porque o projeto não depende dessas bibliotecas.
- **Sem correção:** o caso restante do WebGoat (`ChallengeScreen`) passa o cookie por `Encoding.base64Decode`, que
  monta o texto com `new String(byte[])`; construtores de `String` a partir de bytes não são seguidos.
- Não houve revisão independente nem PIT desta etapa: a mudança é só dados (tabelas de fontes e uma entrada em
  `CONTAINER_READS`), sem lógica nova.
