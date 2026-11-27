# Estratégia de testes e aceite

Fixtures próprias versionadas em código-fonte; gerar artefatos no build sem depender de binários privados. Spring fixture pode depender de spring-web apenas no escopo de teste. Construir archives sintéticos com ZipOutputStream ou ferramenta apropriada; não executar o alvo. Usar @TempDir para saídas. Testes rápidos e integração CLI via subprocesso do NEXUS (não do alvo).

| ID | Caso | Resultado obrigatório |
|---|---|---|
| T01 | JAR simples com 3 classes, campos, interfaces, métodos sobrecarregados | Inventário bate com fixture; descriptors distintos |
| T02 | .class isolado | Inventário correto, sem manifest fictício |
| T03 | Spring Boot layout com BOOT-INF/classes e libs | Classes de app reconhecidas; libs listadas; flag controla análise |
| T04 | Multi-release com base, 11, 21 e target 17/21 | Seleciona 11/21; registra origem; sem flag usa base |
| T05 | Arquivo inválido e truncado; classe corrompida entre válidas | Erro explícito ou parcial conforme contrato |
| T06 | Entradas com ../, absolutas, barras invertidas, duplicatas | Sem escrita fora da saída, diagnóstico, sem resolução ambígua |
| T07 | Limite de entrada, bytes totais, entradas e nested depth | Interrompe leitura no limite configurado, código adequado |
| T08 | Invokestatic, invokespecial, invokevirtual, invokeinterface, lambda | Classificação correta, não promete destino dinâmico |
| T09 | Mesmo método sem debug info | sourceLine null, não inventa linhas |
| T10 | Spring @GetMapping, @PostMapping, @RequestMapping, arrays/aliases | Combina paths/métodos; ANY quando aplicável |
| T11 | Placeholder/custom annotation não suportada e mapping conflitante | Diagnóstico; não inventa URL resolvida |
| T12 | Dependências com e sem pom.properties, nome de arquivo ambíguo | Coordenadas observadas vs inferidas vs desconhecidas |
| T13 | Classe com inicializador que escreveria arquivo se executado | Nenhum efeito colateral do alvo durante análise |
| T14 | Relatórios com Unicode, caracteres XML e Markdown | JSON parseável, GraphML parseável, texto escapado |
| T15 | Duas análises do mesmo artefato e opções | Conteúdo determinístico; separar metadados voláteis |
| T16 | CLI --help, --version, argumento inválido, saída existente | Códigos, mensagens e proteção de overwrite corretos |
| T17 | Artefato sem endpoints, com classes externas não resolvidas | Lista vazia legítima e limitações; nenhuma rota inventada |
| T18 | Strings simulando segredos e comandos | Não executados e não expostos integralmente por padrão |

## Definition of Done
1. `mvn clean verify` (ou `./mvnw`, `./mvnw.cmd`) termina com código 0 no ambiente disponível; registrar quantidade real de testes e versão do JDK.
2. Executar o JAR do NEXUS em uma fixture gerada e verificar JSON, Markdown e GraphML; registrar comandos reais, arquivos e exit codes.
3. Cada finding rastreável a evidência; nenhum campo fabricado; diagnósticos parciais testados.
4. README inclui build, CLI, exemplos e limitações, incluindo ausência de execução, recuperação integral de fonte e resolução dinâmica.
5. Nenhuma vulnerabilidade de arquivo evidente nos casos de teste; revisão independente de archive/IO. Sem promessa de segurança absoluta.
6. Registrar itens não concluídos. Se testes não puderem rodar, fornecer status bloqueado, não sucesso.

## Benchmark posterior (não bloqueia primeira fatia)
Medir tempo, heap e throughput em fixtures reproduzíveis pequenas/médias/grandes, com JDK e hardware registrados. Comparar sequencial/paralelo somente com dados reais. Não inventar metas de performance atingidas.
