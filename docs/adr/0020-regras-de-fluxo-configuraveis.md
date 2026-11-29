# 0020. Regras de fluxo configuráveis

Data: 29/11/2026. Estado: aceita. Estende o
[0012](0012-fluxo-de-dados-sql-dentro-do-metodo.md).

## Contexto

As entradas e os destinos do analisador SQL são tabelas fixas no código (`HttpServletRequest`, `Statement`,
`JdbcTemplate`...). Em código real a entrada costuma vir por um invólucro do próprio projeto (na medição do WebGoat,
`ParameterParser.getRawParameter`), e o analisador só o reconhecia quando o invólucro estava no mesmo JAR e ainda assim
dependia de resumos de retorno. O usuário que conhece o seu código não tinha como dizer ao analisador o que é entrada.

## Decisão

- Novo registro de domínio `FlowRules` (dados puros): listas de **entradas** (o valor devolvido não é confiável, com o
  tipo `INPUT_API`, `ENVIRONMENT` ou `DATABASE`), de **destinos** (a chamada leva um argumento de texto a um banco, com o
  índice do argumento ou, se omitido, o primeiro `String`) e de **propagadores** (todos os argumentos passam ao
  resultado, como um decodificador). Cada regra tem o dono da classe (nome com pontos) e os nomes dos métodos.
- Arquivo JSON, opção `--flow-rules <arquivo>` em todos os comandos de análise:

  ```json
  {"version": 1,
   "inputs": [{"owner": "org.acme.web.ParameterParser", "methods": ["getRawParameter"], "kind": "INPUT_API"}],
   "sinks": [{"owner": "org.acme.db.Runner", "methods": ["run"], "argument": 0}],
   "propagators": [{"owner": "org.acme.util.Codec", "methods": ["decode"]}]}
  ```

- As regras **somam** às tabelas embutidas; não as substituem nem as desligam.
- O arquivo é dado não confiável de tamanho limitado: no máximo 256 KiB e 500 regras; nomes só com letras, dígitos,
  `_`, `$`, `.` e `/`; versão desconhecida, campo desconhecido ou tipo inválido recusam o arquivo com mensagem clara
  (código de saída de uso). Nada do arquivo é executado, carregado como classe ou usado como caminho.
- O relatório diz que regras do usuário foram aplicadas: diagnóstico `INFO` `FLOW_RULES_APPLIED` com as contagens e o
  SHA-256 do arquivo, sem o caminho. O detalhe de cada fonte continua sendo `dono.método`.

## Critérios de aceite

| ID | Critério | Verificação |
|---|---|---|
| A01 | Sem arquivo, o resultado é idêntico ao atual (Benchmark, Juliet, três conjuntos reais, testes existentes) | testes existentes e rodadas |
| A02 | Uma entrada declarada faz o valor devolvido ser fonte do tipo pedido, em método próprio e por resumo de retorno | teste com bytecode gerado |
| A03 | Um destino declarado, com índice explícito ou padrão, gera achado e entra no resumo de sumidouro | teste |
| A04 | Um propagador declarado leva a origem dos argumentos ao resultado | teste |
| A05 | Arquivo inválido (JSON, versão, campo, nome, tamanho, quantidade) é recusado sem efeito parcial | testes de leitura e da CLI |
| A06 | O diagnóstico `FLOW_RULES_APPLIED` aparece só quando há regras e não contém o caminho | teste |
| A07 | Medição: o WebGoat de 2016 só com as lições (0 de 17 sem regras) passa a achar os casos com um arquivo de 1 regra de entrada | rodada, declarada como ajuste |

## Fora de escopo

Regras para outros tipos de falha (arquivos, rede, segredos) e regras que desliguem fontes embutidas. Ficam para os
próximos passos do roteiro, cada um com um conjunto rotulado antes.

## Decisões de detalhe e limites (depois da implementação)

- **Índice do destino vale para todas as sobrecargas.** A regra é por dono e nome do método, sem descritor. Com
  `argument: 1`, uma sobrecarga `run(String)` com um só argumento deixa de ser destino, mesmo que o primeiro `String`
  a tornasse. Duas regras para o mesmo método com índices diferentes: vale a última. Quem precisa de outra coisa
  declara o método sem índice.
- **Nomes só ASCII**: letras, dígitos, `_` e `$`, cada trecho de um nome de classe separado por `.` ou `/`. Nomes com
  letras Unicode e `<init>` não podem ser declarados.
- **Precedência das entradas:** ambiente, depois banco, depois entrada comum. Uma regra que redeclara um método
  embutido sob outro tipo pode ser encoberta pela tabela embutida. Uma entrada declarada para uma classe do próprio
  artefato não passa pelos resumos de retorno, então o detalhe da fonte é `dono.método`.
- **Custo:** cada análise de classe copia as tabelas embutidas (algumas dezenas de conjuntos pequenos), mesmo sem
  regras. Não foi medido como problema; fica como candidato a otimização compartilhando tabelas imutáveis quando não há
  arquivo.

## Revisão independente (29/11/2026)

Revisor só de leitura, sem ver as conclusões do autor. Confirmados e corrigidos com teste: o limite de tamanho não
valia para arquivos que não são regulares (pipe, dispositivo; agora só arquivo regular e leitura limitada em
`MAX_BYTES + 1`); conteúdo depois do objeto JSON era aceito em silêncio (agora recusado); a mensagem de tipo inválido
repetia o valor do arquivo (agora só os valores permitidos); BOM UTF-8 era recusado (agora aceito); com `diff` o arquivo
era lido duas vezes (agora uma); o diagnóstico `FLOW_RULES_APPLIED` pode ser descartado se o registro estiver cheio
(agora é o primeiro a ser emitido). Testes reforçados: resumos de retorno e resumo de destino (critérios A02 e A03),
caso de arquivo `.class`, mensagem exata do diagnóstico, e controles positivos nos testes que passariam com as regras
ignoradas. Sem defeito: limites de profundidade e de números do parser, duplicatas e campos desconhecidos, nenhuma
regex com retrocesso (a de nome de classe foi trocada por verificação trecho a trecho depois que o SpotBugs apontou
risco de ReDoS), sem vazamento de caminho, comportamento sem arquivo idêntico.
