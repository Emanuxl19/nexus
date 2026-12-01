# Mudanças

Mudanças visíveis para quem usa o NEXUS, da mais recente para a mais antiga. O número do esquema do relatório
JSON (`schemaVersion`) é independente do número da versão da ferramenta.

## Não lançado

### Novo

- **Listas e mapas com estado conhecido.** Ler um elemento de uma lista ou de um mapa construído em linha reta (`ArrayList`, `LinkedList`, `HashMap`, `LinkedHashMap`, com `add`, `remove(índice)` e `put(chave literal)`) toma a origem do elemento exato, e cai no comportamento anterior em qualquer dúvida: desvio, escape, operação desconhecida, índice ou chave fora do estado (ADR 0027). OWASP Benchmark (conjunto de ajuste), com falso positivo mantido em 0,0%: SQL de 0,625 para 0,820, caminho de 0,602 para 0,782 e comando de 0,611 para 0,865; os demais conjuntos inalterados.
- **Propriedades preenchidas pelo framework e resumos de biblioteca.** O campo de texto que um `setX` de ação do Struts 2 ou de formulário do Struts 1 guarda é entrada (a classe é reconhecida pela hierarquia do artefato até `ActionSupport`, `Action` ou `ActionForm`), inclusive lido por um getter; e as funções de resumo de texto quebradas de bibliotecas (`DigestUtils` do Spring e do commons-codec, `HmacUtils.hmacMd5`, `Hashing.md5` e `sha1` do Guava) são `WEAK_CRYPTO_CANDIDATE` (ADR 0025). No `dvja` (conjunto de ajuste) de 0 para 5 de 5; conjuntos de antes e projetos comuns inalterados. Detalhes em `docs/AVALIACAO_INDEPENDENTE.md`.
- **Injeção de comando.** Achado `COMMAND_INJECTION_CANDIDATE` (status `INFERRED`, ADR 0024) para `Runtime.exec` e `ProcessBuilder`, inclusive quando o comando está num vetor ou numa lista criados no método (também vale para `Paths.get(base, String...)`). OWASP Benchmark `cmdi` (conjunto de ajuste): acerto 61,1% e falso positivo 0,0%; Juliet CWE-78: 74,5% e 2,7%; código real: 9 de 10 inícios de processo, 1 falso positivo em 3 seguros. SQL, caminho e SSRF inalterados. Detalhes em `docs/AVALIACAO_COMANDO.md`.
- **Correções do motor de fluxo.** `getHeaderNames` é entrada; os codificadores base64 propagam o valor; um `switch` sobre `charAt` de texto constante (ou sobre qualquer chave constante) mantém só o caso escolhido (`ConstantPruner`, ADR 0023). No OWASP Benchmark (conjunto de ajuste): SQL de 0,425 para 0,625 (falso positivo de 10,8% para 0,0%) e caminho de 0,206 para 0,602 (de 17,0% para 0,0%); Juliet e os conjuntos reais, inalterados.
- **Caminho de arquivo e SSRF.** Achados `PATH_TRAVERSAL_CANDIDATE` e `SSRF_CANDIDATE` (status `INFERRED`, ADR 0022): o motor de fluxo do SQL passou a ter famílias de destino (SQL, caminho, SSRF), com as mesmas entradas e propagadores. Destinos de caminho: `File`, `FileInputStream`, `FileOutputStream`, `FileReader`, `FileWriter`, `RandomAccessFile`, `Paths.get`, `Path.of`, `Path.resolve`; de SSRF: `new URL`, `URI.create`, `RestTemplate`, `Jsoup.connect`. SQL inalterado. OWASP Benchmark `pathtraver`: acerto 37,6% e falso positivo 17,0%; Juliet CWE-23 e 36: 74,5% e 2,7%; código real (3 projetos, rótulos às cegas): 17 de 22 vulneráveis e 21 falsos positivos em 261 seguros. Detalhes em `docs/AVALIACAO_CAMINHO.md`.
- **Erratum do SQL.** O falso positivo do Juliet CWE-89 publicado como 0,0% era 2,7% (60 de 2.220): o pontuador não reconhecia as classes `_81_goodG2B`. Ver `docs/AVALIACAO_SQLI.md`.
- **Segredos fixos e criptografia fraca (candidatos).** Achados `WEAK_CRYPTO_CANDIDATE`, `WEAK_RANDOM_CANDIDATE`, `HARDCODED_SECRET_CANDIDATE` e `INSECURE_COOKIE_CANDIDATE` (status `INFERRED`, ADR 0021) para algoritmo constante fraco, `java.util.Random`/`Math.random`, senha ou chave escrita no código e `Cookie.setSecure(false)`. O valor do segredo nunca vai ao relatório, só o comprimento. No OWASP Benchmark: `crypto` 130 de 130, `weakrand` 218 de 218, `securecookie` 36 de 36 e `hash` 89 de 129, sem falso positivo; no Juliet: 67,3% de acerto e 12,0% de falso positivo (todos o `AES` sem modo, que o Juliet rotula como seguro). Detalhes e limites em `docs/AVALIACAO_CRIPTO.md`; script `scripts/security_eval.py`. Em código real (Security Shepherd e WebGoat, rótulos às cegas): 9 de 25 vulneráveis achados e 4 falsos positivos em 38 casos seguros; segredo fixo e uso errado de algoritmo forte ficam de fora. Segunda rodada: chave de assinatura de token (jjwt, auth0) como segredo fixo e `addCookie` sem `setSecure` no método (Juliet CWE-614 de 0 para 16 de 17; WebGoat 10 de 20). Conjunto nunca visto (`java-sec-code`): 2 de 10 vulneráveis achados e 4 falsos positivos em 12 casos seguros (cookie que apaga com `null`, segredo em campo estático e `.password(...)` do Spring ficam de fora).
- **Regras de fluxo.** `--flow-rules <arquivo>` (JSON, ADR 0020) declara entradas, destinos de SQL e propagadores do projeto; o relatório registra `FLOW_RULES_APPLIED` com o SHA-256 do arquivo.
- **Candidatos a SQL Injection.** Achado `SQL_INJECTION_CANDIDATE` (status `INFERRED`) quando um texto montado a
  partir de parâmetro ou de API de leitura de entrada chega ao SQL de uma chamada de banco dentro do mesmo método.
  Poda ramos impossíveis decididos por constantes inteiras e segue métodos auxiliares de um nível (resumos de retorno), leituras de `Map`/`List`/`Enumeration` e índice de
  array. Segue `String.split`, nomes de arquivo enviado, campos String da própria classe com fonte externa e resumos de retorno em até 4 níveis de método auxiliar, não avalia condições, e não é vulnerabilidade
  confirmada. Diagnóstico novo: `SQL_FLOW_SKIPPED`.
- **Medição em conjunto rotulado.** No OWASP Benchmark (504 casos de SQLi): acerto 53,3% e falsos positivos 10,8%.
  Detalhes e como reproduzir em `docs/AVALIACAO_SQLI.md`; script `scripts/owasp_benchmark_eval.py`.
  No Juliet Java (CWE-89, conjunto independente): acerto 57,7% e falsos positivos 0,0%; `scripts/juliet_eval.py`.
- **Achado reportado onde o valor é não confiável.** Um método que recebe parâmetro e o leva ao SQL não é mais acusado quando o próprio artefato o chama; o achado aparece na chamada que passa um valor externo (`viaHelper`). Fontes novas com tipo próprio: `ENVIRONMENT` (`System.getenv`/`getProperty`) e `DATABASE` (`ResultSet.getString`).

## 0.2.0 — 28/11/2026

### Novo

- **Listas e mapas com estado conhecido.** Ler um elemento de uma lista ou de um mapa construído em linha reta (`ArrayList`, `LinkedList`, `HashMap`, `LinkedHashMap`, com `add`, `remove(índice)` e `put(chave literal)`) toma a origem do elemento exato, e cai no comportamento anterior em qualquer dúvida: desvio, escape, operação desconhecida, índice ou chave fora do estado (ADR 0027). OWASP Benchmark (conjunto de ajuste), com falso positivo mantido em 0,0%: SQL de 0,625 para 0,820, caminho de 0,602 para 0,782 e comando de 0,611 para 0,865; os demais conjuntos inalterados.
- **Propriedades preenchidas pelo framework e resumos de biblioteca.** O campo de texto que um `setX` de ação do Struts 2 ou de formulário do Struts 1 guarda é entrada (a classe é reconhecida pela hierarquia do artefato até `ActionSupport`, `Action` ou `ActionForm`), inclusive lido por um getter; e as funções de resumo de texto quebradas de bibliotecas (`DigestUtils` do Spring e do commons-codec, `HmacUtils.hmacMd5`, `Hashing.md5` e `sha1` do Guava) são `WEAK_CRYPTO_CANDIDATE` (ADR 0025). No `dvja` (conjunto de ajuste) de 0 para 5 de 5; conjuntos de antes e projetos comuns inalterados. Detalhes em `docs/AVALIACAO_INDEPENDENTE.md`.
- **Injeção de comando.** Achado `COMMAND_INJECTION_CANDIDATE` (status `INFERRED`, ADR 0024) para `Runtime.exec` e `ProcessBuilder`, inclusive quando o comando está num vetor ou numa lista criados no método (também vale para `Paths.get(base, String...)`). OWASP Benchmark `cmdi` (conjunto de ajuste): acerto 61,1% e falso positivo 0,0%; Juliet CWE-78: 74,5% e 2,7%; código real: 9 de 10 inícios de processo, 1 falso positivo em 3 seguros. SQL, caminho e SSRF inalterados. Detalhes em `docs/AVALIACAO_COMANDO.md`.
- **Correções do motor de fluxo.** `getHeaderNames` é entrada; os codificadores base64 propagam o valor; um `switch` sobre `charAt` de texto constante (ou sobre qualquer chave constante) mantém só o caso escolhido (`ConstantPruner`, ADR 0023). No OWASP Benchmark (conjunto de ajuste): SQL de 0,425 para 0,625 (falso positivo de 10,8% para 0,0%) e caminho de 0,206 para 0,602 (de 17,0% para 0,0%); Juliet e os conjuntos reais, inalterados.
- **Caminho de arquivo e SSRF.** Achados `PATH_TRAVERSAL_CANDIDATE` e `SSRF_CANDIDATE` (status `INFERRED`, ADR 0022): o motor de fluxo do SQL passou a ter famílias de destino (SQL, caminho, SSRF), com as mesmas entradas e propagadores. Destinos de caminho: `File`, `FileInputStream`, `FileOutputStream`, `FileReader`, `FileWriter`, `RandomAccessFile`, `Paths.get`, `Path.of`, `Path.resolve`; de SSRF: `new URL`, `URI.create`, `RestTemplate`, `Jsoup.connect`. SQL inalterado. OWASP Benchmark `pathtraver`: acerto 37,6% e falso positivo 17,0%; Juliet CWE-23 e 36: 74,5% e 2,7%; código real (3 projetos, rótulos às cegas): 17 de 22 vulneráveis e 21 falsos positivos em 261 seguros. Detalhes em `docs/AVALIACAO_CAMINHO.md`.
- **Erratum do SQL.** O falso positivo do Juliet CWE-89 publicado como 0,0% era 2,7% (60 de 2.220): o pontuador não reconhecia as classes `_81_goodG2B`. Ver `docs/AVALIACAO_SQLI.md`.
- **Chamadas a métodos herdados são resolvidas.** Quando o dono simbólico não declara o método e um supertipo
  presente no artefato declara, a referência sai com resolução `DECLARED_ON_SUPERTYPE` e aponta a classe que
  declara. Na autoanálise, 3.342 das 3.747 chamadas antes `UNRESOLVED` passaram a ser resolvidas.
- **Anotações compostas do Spring geram endpoint.** Uma anotação do artefato que carrega um mapeamento contribui
  esse mapeamento, com os atributos `@AliasFor` explícitos aplicados. O achado sai com status `INFERRED` e a chave
  `viaAnnotations`.
- **Comando `diff`.** Compara dois artefatos: classes, membros, endpoints declarados e dependências.
- **Comando `decompile`.** Grava uma reconstrução em Java das classes pedidas, feita pelo Vineflower 1.12.0. O
  texto não é o código original e não é redigido.
- **Atalho `nexus.cmd`** para Windows, que localiza o Java 21 e o JAR.
- Diagnósticos novos: `HIERARCHY_SEARCH_LIMITED`, `DECOMPILE_FAILED`, `DECOMPILE_TIMED_OUT`, `DECOMPILE_SKIPPED`,
  `DECOMPILE_CLASS_NOT_FOUND`, `DECOMPILE_AMBIGUOUS_CLASS`.

### Mudou (atenção para quem lê o JSON)

- `schemaVersion` do relatório de análise foi de `1.0` para `1.1`.
- `callReferences[].resolution` ganhou os valores `DECLARED_ON_SUPERTYPE` e `AMBIGUOUS_SUPERTYPE`.
- `callReferences[].target` ganhou o campo `declaringClass`. `target.entry` passa a ser a entrada da classe que
  declara o método, que pode ser diferente da do dono.
- Achados `DECLARED_ENDPOINT` vindos de anotação composta têm `status` `INFERRED` e a chave `viaAnnotations`. Os
  demais endpoints não mudaram, nem os seus identificadores.
- A mensagem de `COMPOSED_MAPPING_UNSUPPORTED` passou a dizer qual atributo impediu a resolução. Um elemento com
  esse diagnóstico não gera endpoint.
- Um atributo de anotação composta com nome de atributo de mapeamento (`path`, `method`, `params`, `headers`,
  `consumes`, `produces`) e sem `@AliasFor` gera diagnóstico em vez de endpoint, porque a sobrescrita por nome
  depende da versão do Spring.
- O limite de entradas (`--max-entries`) vale por arquivo; cada biblioteca aninhada é contada à parte.
- Dois textos da lista `limitations` do relatório foram reescritos.
- O JAR executável passou a empacotar o Vineflower e foi de 3,0 MB para 4,3 MB.

### Corrigido

- Bytes de entradas-diretório eram lidos fora do limite `--max-total-bytes`.
- Um arquivo ZIP64 saía sem aviso de que a contagem de entradas não foi conferida
  (`ARCHIVE_ENTRY_COUNT_UNVERIFIED`).
- Um class file com anotação cujo tipo é um descritor de método derrubava a análise inteira; agora gera
  `CLASS_PARSE_FAILED` só para aquela entrada.
- Um orçamento de tempo muito grande estourava a conta e expirava de imediato.
- Listas e mapas aninhados em valores de anotação e de achado podiam ser alterados por quem os forneceu.

### Segurança

- O comando `decompile` abre uma exceção documentada à regra de não carregar classes a partir de dado analisado:
  o Vineflower carrega classes do JDK, por nome, sem inicializá-las. Os demais comandos não mudaram. Ver
  `SECURITY.md` e `docs/adr/0011-decompilacao-opcional-com-vineflower.md`.

## 0.1.0 — 26/11/2026

Primeira versão: comandos `analyze`, `inspect`, `graph` e `report`; inventário de classes, referências de chamada
e grafo, endpoints declarados do Spring MVC/WebFlux, dependências, indicadores de SQL/JDBC/JPA; relatórios em
JSON, Markdown e GraphML; leitura de JAR, JAR Spring Boot e `.class` com limites contra arquivo hostil.
