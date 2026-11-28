# 0010. O `diff` compara duas análises, não os bytes dos artefatos

Data: 27/11/2026. Estado: aceita.

## Contexto

A v0.2 previa comparar duas versões de um artefato. Comparar bytes não serve: uma recompilação muda ordem de
entradas, datas e constantes sem mudar o significado. O NEXUS já extrai de cada artefato um modelo determinístico.

## Decisão

- `nexus diff <antigo> <novo>` roda a análise normal nos dois arquivos e compara os dois `AnalysisResult` em
  `ArtifactComparator`, que não lê arquivo nenhum.
- Identidade: classe pelo nome; método e campo por nome e descriptor; endpoint por caminho, método HTTP e handler;
  dependência por papel e coordenadas (`grupo:artefato`, só o artefato, ou o nome do arquivo), sem a versão.
- Classe definida mais de uma vez em qualquer dos lados não é comparada e é listada à parte.
- O corpo de um método é comparado só pela contagem de instruções, que é o que a análise guarda.
- O relatório tem esquema próprio (`1.0`), independente do esquema do relatório de análise.
- Códigos de retorno seguem os demais comandos: 0 com as duas análises completas, 3 se alguma foi parcial, 4 para
  entrada recusada. Haver diferença não altera o código; o JSON traz `identical`.

## Consequências

- Uma mudança de corpo que mantém a contagem de instruções não é reportada. A limitação está em todo relatório.
- Renomear aparece como remoção mais adição; mudar o caminho de um endpoint também.
- Membros gerados pelo compilador (lambdas) podem aparecer como removidos e adicionados por uma mudança alheia.
- Diferente do `diff` do Unix, o código de retorno não serve para testar se houve mudança.
- Detectar mudança de corpo com precisão exigiria guardar um resumo (hash) das instruções de cada método, o que
  aumentaria o modelo e o relatório; fica para quando houver necessidade demonstrada.
