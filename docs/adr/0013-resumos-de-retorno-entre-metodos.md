# 0013. Resumos de retorno para seguir o fluxo por métodos auxiliares

Data: 28/11/2026. Estado: aceita. Estende o [0012](0012-fluxo-de-dados-sql-dentro-do-metodo.md).

## Contexto

A medição no OWASP Benchmark (ver `docs/AVALIACAO_SQLI.md`) mostrou taxa de acerto de 3,3% para a análise de um
método só. A maior parte dos casos perdidos monta o texto SQL num método auxiliar, em outra classe.

## Decisão

- Primeira passada, no parser: para cada método de classe de aplicação que devolve `String`, calcula um
  `ReturnSummary` (quais parâmetros e se alguma API de entrada chegam ao valor devolvido).
- Segunda passada, `SqlFlowPass`, depois que todas as classes foram lidas: cada classe que chama um sumidouro é
  analisada de novo com os resumos de todas as classes. Uma chamada a método com resumo propaga o que o resumo diz.
- Os bytes das classes com sumidouro ficam retidos até a segunda passada, limitados a 256 MiB por análise
  (`ParseBudget`). Passando do limite, a classe é analisada na hora, sem resumos: perde alcance, nunca falha.
- Resumos de um nível: o que um método auxiliar recebe de outro método auxiliar não é seguido. A busca é pelo dono
  simbólico da chamada, sem resolver sobrescritas.
- Também entram: `URLDecoder.decode`, `Cookie.getValue`, `getHeaders`/`getParameterNames`, leituras de `Map`,
  `List`, `Enumeration` e `Iterator` pelo receptor, e índice de array.

## Consequências

- Acerto 29,8% e falsos positivos 18,1% depois dos resumos; 40,8% e 26,7% com contêineres. Sem avaliação de
  condições, ramos impossíveis continuam gerando candidatos.
- A análise deixa de ser por classe: o resultado de uma classe depende das outras. A ordem não muda o resultado,
  porque os resumos são montados antes de qualquer varredura.
- Custo de memória proporcional às classes com sumidouro; limite explícito acima.
