# Registros de decisão de arquitetura

Cada registro guarda uma decisão que não é óbvia lendo o código: o contexto, o que foi decidido e o que isso custa.
Um registro não é editado depois de aceito; uma decisão nova que o substitua ganha outro número e cita o anterior.

| Nº | Decisão | Data |
|---|---|---|
| [0001](0001-nunca-executar-o-artefato.md) | O artefato analisado nunca é carregado nem executado, e isso é regra de teste | 26/11/2026 |
| [0002](0002-copia-defensiva-nos-records.md) | Records copiam as coleções que recebem, em vez de suprimir o alerta | 26/11/2026 |
| [0003](0003-ratchet-de-cobertura-e-mutacao.md) | Limites de cobertura e de mutação só sobem | 26/11/2026 |
| [0004](0004-limite-de-entradas-por-arquivo.md) | O limite de entradas vale por arquivo, não para a soma | 27/11/2026 |
| [0005](0005-scanners-como-binarios-conferidos.md) | Gitleaks e OSV-Scanner como binários conferidos por checksum, fora do Maven | 27/11/2026 |
| [0006](0006-pit-e-fuzzing-fora-do-verify.md) | PIT e fuzzing com mutação ficam fora do `verify` (o PIT depois passou a cobrir o projeto inteiro; ver `QUALITY_GATE.md`) | 27/11/2026 |
| [0007](0007-hierarquia-so-dentro-do-artefato.md) | A busca na hierarquia de tipos só responde com o que está no artefato | 27/11/2026 |
| [0008](0008-anotacao-composta-so-sem-aliasfor.md) | Anotação composta só é resolvida quando não usa `@AliasFor` | 27/11/2026 |
| [0009](0009-aliasfor-explicito-e-convencao-de-nome.md) | `@AliasFor` explícito é aplicado; sobrescrita por nome não | 27/11/2026 |
| [0010](0010-diff-compara-analises.md) | O `diff` compara duas análises, não os bytes dos artefatos | 27/11/2026 |
| [0011](0011-decompilacao-opcional-com-vineflower.md) | Decompilação opcional com Vineflower, isolada em um pacote | 27/11/2026 |
| [0012](0012-fluxo-de-dados-sql-dentro-do-metodo.md) | Detecção de SQL Injection por fluxo de dados dentro do método | 28/11/2026 |
| [0013](0013-resumos-de-retorno-entre-metodos.md) | Resumos de retorno para seguir o fluxo por métodos auxiliares | 28/11/2026 |
| [0014](0014-poda-de-ramos-por-constantes-inteiras.md) | Poda de ramos impossíveis por constantes inteiras | 28/11/2026 |
| [0015](0015-resumos-de-sumidouro-e-fontes-de-ambiente-e-banco.md) | Resumos de sumidouro e fontes de ambiente e de banco | 28/11/2026 |
| [0016](0016-fluxo-por-campos-da-propria-classe.md) | Fluxo por campos da própria classe | 29/11/2026 |
| [0017](0017-resumos-de-retorno-em-varios-niveis.md) | Resumos de retorno em vários níveis | 29/11/2026 |
| [0018](0018-split-e-fontes-de-upload.md) | `String.split` e fontes de upload | 29/11/2026 |
| [0019](0019-texto-decodificado-de-bytes-e-get-de-qualquer-dono.md) | Texto decodificado de bytes e `get(Object)` de qualquer dono | 29/11/2026 |
| [0020](0020-regras-de-fluxo-configuraveis.md) | Regras de fluxo configuráveis | 29/11/2026 |
| [0021](0021-segredos-fixos-e-criptografia-fraca.md) | Segredos fixos e criptografia fraca | 29/11/2026 |
| [0022](0022-caminho-de-arquivo-e-ssrf-pelo-motor-de-fluxo.md) | Caminho de arquivo e SSRF pelo motor de fluxo | 30/11/2026 |
| [0023](0023-entradas-propagadores-e-poda-de-switch-por-constante.md) | Entradas, propagadores e poda de `switch` por constante | 30/11/2026 |
| [0024](0024-injecao-de-comando-e-conteudo-de-vetores-e-listas.md) | Injeção de comando e conteúdo de vetores e listas | 30/11/2026 |
| [0025](0025-propriedades-ligadas-pelo-framework-e-resumos-de-biblioteca.md) | Propriedades ligadas pelo framework e resumos de texto de biblioteca | 30/11/2026 |
| [0026](0026-dado-sensivel-em-log-arquivo-e-rede.md) | Dado sensível em log, arquivo e rede (proposta, sem implementação) | 01/12/2026 |
| [0027](0027-listas-e-mapas-com-estado-conhecido.md) | Listas e mapas com estado conhecido (implementada; medição final após a revisão pendente) | 01/12/2026 |
