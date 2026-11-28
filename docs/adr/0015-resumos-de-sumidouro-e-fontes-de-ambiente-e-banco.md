# 0015. Resumos de sumidouro e fontes de ambiente e de banco

Data: 28/11/2026. Estado: aceita. Estende o [0013](0013-resumos-de-retorno-entre-metodos.md) e o
[0014](0014-poda-de-ramos-por-constantes-inteiras.md).

## Contexto

Num segundo conjunto, independente do que serviu para ajustar (Juliet Java, CWE-89), a pontuação foi 0,274 (ver
`docs/AVALIACAO_SQLI.md`). Duas causas medidas: um método auxiliar que recebe parâmetro e o leva ao SQL era acusado
mesmo quando todos os chamadores passam constantes (19,5% de falsos positivos, igual em todas as fontes), e
variáveis de ambiente, propriedades e valores lidos do banco não eram reconhecidos como fonte.

## Decisão

- **Resumo de sumidouro:** para cada método, o conjunto de parâmetros que chegam ao argumento SQL de uma chamada de
  banco. Chamadas entre métodos do artefato propagam esse conjunto até não mudar mais (no máximo 20 rodadas), de
  modo que uma cadeia de auxiliares é seguida até o fim.
- **Onde o achado aparece:** na chamada que passa um valor realmente não confiável a um método com resumo de
  sumidouro (`viaHelper = true`), e dentro de um método só quando nada no artefato o chama. Num método que o próprio
  artefato chama, o parâmetro deixa de contar como fonte, porque o veredito é dos chamadores. Um ponto de entrada
  (controlador, `main`) continua sendo acusado pelos seus parâmetros.
- **Fontes novas, com tipo próprio** para o usuário filtrar: `ENVIRONMENT` (`System.getenv`, `System.getProperty`,
  `Properties.getProperty`) e `DATABASE` (`ResultSet.getString`, `getNString`, `getObject`). Se esses valores são
  não confiáveis é decisão de política do usuário, não só técnica; o relatório diz de onde veio cada um.
- **Retenção:** a segunda passada retém também as classes que fazem chamadas a código do artefato com argumento de
  texto, e não só as que têm sumidouro, dentro do mesmo limite de 256 MiB. Acima de 200.000 chamadas registradas,
  o excedente é contado em `SQL_FLOW_SKIPPED`.

## Consequências

- Juliet: de 0,274 para 0,577 (acerto 46,8% → 57,7%, falsos positivos 19,5% → 0,0%). Benchmark inalterado (0,425).
- **Risco novo:** um método chamado só por código que o analisador não enxerga (reflexão, lambdas, injeção de
  dependência, chamada por interface ou sobrescrita) é tratado como "chamado" se houver qualquer chamada simbólica a
  ele, e o veredito sobe para um chamador que talvez não exista. A busca é pelo dono simbólico da chamada.
- Falsos negativos que restam: fluxo por campos da classe, contêineres exóticos, sobrescrita e interface.

## Revisão independente (28/11/2026)

Um revisor só de leitura, sem ver as conclusões do autor, devolveu CHANGES_REQUIRED. Cada ponto foi conferido contra o código antes de agir:

- **Corrigidos:** parâmetro reatribuído perdido na mesclagem (o `merge` do `SourceInterpreter` une os produtores, então o parâmetro, que tinha conjunto vazio, virava a outra escrita; agora cada parâmetro tem um produtor-marcador); memória sem limite por `max_locals` (agora o produto instruções × (locais + pilha) é limitado a 10 milhões e o método conta em `SQL_FLOW_SKIPPED`); orçamento de 2 milhões de passos por método; teto de 20.000 chamadas registradas por classe; propagação de sumidouro sem teto de rodadas (os conjuntos só crescem, então termina); achados duplicados do mesmo ponto de chamada; chamada recursiva contada como "chamado"; fallback de retenção que perdia fluxos entre classes sem avisar; métodos de resumo que falhavam em silêncio; texto das limitações desatualizado.
- **Documentados, sem correção:** resumos de retorno de um nível só (um auxiliar que devolve o resultado de outro auxiliar fica opaco), `Locale` e outros objetos tratados como possível portador de SQL, `append(char[],int,int)` e `DUP_X1`/`DUP2` não seguidos, e método chamado só por reflexão ou injeção tratado como chamado.

## Incidente: o CI do commit 1036d47 falhou

O gate local passou (branches 93,13%), mas o CI no GitHub reprovou na cobertura de branches (92% contra o mínimo de 93%) nos três ambientes. Causa: o `HostileInputFuzzTest` roda 924 casos aqui, por causa de um corpus local (`.cifuzz-corpus`, ignorado pelo git), e 10 no CI. O corpus inflava a cobertura local. Para repetir o que o CI vê, o gate deve rodar com esse diretório fora do lugar. Com a correção e os testes novos: 97,59% de linhas e 93,50% de branches nessa condição.
