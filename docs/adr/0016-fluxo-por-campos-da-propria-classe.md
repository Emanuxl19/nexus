# 0016. Fluxo por campos da própria classe

Data: 29/11/2026. Estado: aceita. Estende o [0012](0012-fluxo-de-dados-sql-dentro-do-metodo.md) e o
[0015](0015-resumos-de-sumidouro-e-fontes-de-ambiente-e-banco.md).

## Contexto

Entre os falsos negativos medidos no Juliet (cerca de 69 casos por fonte) estava o valor guardado num campo por um método
e enviado ao banco por outro. O analisador só seguia variáveis locais, parâmetros e retornos.

## Decisão

- Para cada classe, antes de varrer os sumidouros, procurar escritas (`PUTFIELD`, `PUTSTATIC`) de `String` em campos da
  **própria** classe e guardar as fontes externas do valor escrito (entrada, ambiente, banco), por nome e descritor
  do campo. Repete até não aprender nada novo, no máximo 4 rodadas, para seguir um campo copiado de outro.
- Uma leitura (`GETFIELD`, `GETSTATIC`) desse campo, em qualquer método da classe, passa a trazer essas fontes. O detalhe
  do achado ganha o sufixo `via field <nome>`.
- A poda de constantes é aplicada uma vez por método antes das duas etapas, e os ordinais de evidência continuam
  sendo calculados antes dela.

## Consequências

- Juliet CWE-89: acerto de 57,7% para 59,6% (1.280 para 1.324 de 2.220); falsos positivos continuam 0,0%. OWASP
  Benchmark inalterado (0,425), pois não usa campos.
- **Limites, de propósito:** só campos da mesma classe; só fontes externas, não parâmetro (um campo gravado por
  `remember(String)` não gera achado, porque o veredito depende de quem chama `remember`); só `String`; sem ordem de
  execução (basta existir uma escrita externa em algum método); sem herança, sem campos de outras classes, sem
  campos de `StringBuilder` ou arrays. Um campo escrito com valor externo e depois sobrescrito por constante antes da
  leitura é acusado (falso positivo possível).
- Os métodos com escrita de `String` em campo passam a ser analisados mesmo sem sumidouro; é custo extra limitado
  pelos mesmos tetos de instruções, frames e passos.
