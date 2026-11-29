# 0017. Resumos de retorno em vários níveis

Data: 29/11/2026. Estado: aceita. Substitui a restrição de "um nível" do [0013](0013-resumos-de-retorno-entre-metodos.md)
e corrige a coleta de campos do [0016](0016-fluxo-por-campos-da-propria-classe.md).

## Contexto

A terceira medição (WebGoat-Lessons, ver `docs/AVALIACAO_SQLI.md`) acertou 6 de 17 chamadas vulneráveis. Duas causas
foram confirmadas lendo o código: `getRawParameter(nome, padrão)` chama `getRawParameter(nome)` (dois níveis de
resumo, que não eram seguidos) e a coleta de campos do ADR 0016 não usava os resumos de retorno (defeito).

## Decisão

- **Rodadas de resumo.** Depois da primeira passada, `SqlFlowPass.deepen` recalcula os resumos das classes retidas
  usando os da rodada anterior. Cada rodada acrescenta um nível. Os resumos só crescem (união dos parâmetros, OU da
  marca de entrada), então o processo termina; o teto é de 3 rodadas (até 4 níveis ao todo).
- **Só o que mudou.** Em cada rodada só são reanalisados os métodos que chamam algo aprendido na rodada anterior.
- **Rodada de conferência.** Depois das 3 rodadas, uma quarta é calculada e não aplicada: se ainda aprende algo, os
  encadeamentos mais fundos não são seguidos e a análise soma 1 em `SQL_FLOW_SKIPPED`. Se o resumo se estabilizou
  exatamente no limite, não há aviso.
- **Método perdido.** Um método que passa a não ser analisável (profundidade ou passos) depois que os resumos novos
  são aplicados, e era analisável antes, é contado em `SQL_FLOW_SKIPPED`. Se já falhava na primeira passada, não é
  contado de novo aqui. Um mesmo método ainda pode ser contado por mais de uma etapa (resumo e varredura), então o
  número é de eventos de falha, não de métodos distintos.
- **Campos.** A coleta de campos passa a receber os resumos de retorno.

## Consequências

- WebGoat (lições + container): 6 de 17 para 11 de 17 (35,3% → 64,7%), falsos positivos 1 de 74. Benchmark (0,425) e
  Juliet (0,596) inalterados.
- Custo: até 4 análises a mais por método que devolve `String` e chama algo aprendido; limitado pelos tetos por método.
  Não há teto global de tempo.
- **Limites:** classes sem sumidouro nem chamada rastreável não são retidas, então um auxiliar sem argumentos nelas
  (`String nome() { return Outra.valor(); }`) corta a cadeia sem aviso. A marca "entrada" de um resumo vale para
  qualquer fonte externa (ambiente e banco incluídos) e aparece como `INPUT_API (returns input)`.
- O conjunto WebGoat serviu para achar o defeito dos campos e deixou de ser independente depois disso; o número de
  35,3% anterior à correção continua sendo a medida independente.

## Revisão independente (29/11/2026)

Revisor só de leitura, sem ver as conclusões do autor. Confirmados e corrigidos com teste: aviso falso quando o resumo
se estabiliza exatamente na última rodada; método que ficava incompleto na rodada sem sinalização; custo de reanalisar
tudo a cada rodada (agora só o que mudou); testes que só exerciam a marca de entrada (novo `ParamChain` cobre o mapa de
parâmetros, inclusive com ordem trocada, e o caso sem aviso); fusão de resumos para a mesma chave em duas classes.
Registrado sem correção: a lacuna de retenção descrita acima. Termination, monotonicidade, determinismo e ausência de
estado compartilhado na poda foram conferidos pelo revisor.
