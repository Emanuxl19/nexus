# Especificação funcional — NEXUS v0.1

## Escopo e usuário
Engenheiro que precisa compreender um artefato JVM próprio ou autorizado cuja documentação está incompleta. A análise deve ocorrer offline, sem executar a aplicação. O MVP não é decompilador completo, scanner de exploração, plataforma de pentest nem recuperador garantido de código original.

## Contrato CLI (proposto)
`nexus analyze <file> --out <dir> [--target-java 21] [--include-libs] [--format json|markdown|all]`
`nexus inspect <file> --classes|--endpoints|--dependencies|--calls [--target-java 21]`
`nexus graph <file> --format graphml --out <file>`
`nexus report <file> --format markdown --out <file>`
`nexus --help`, `nexus --version`.
Comandos podem recalcular a análise; não exigir cache. Empacotar um JAR executável do próprio NEXUS; nos exemplos de build usar `java -jar <nexus-built.jar> ...`. STDOUT para resultado solicitado; STDERR para diagnósticos; UTF-8. Sem overwrite implícito de relatórios existentes (opção explícita `--overwrite`). Códigos: 0 completo, 1 erro inesperado, 2 uso inválido, 3 resultado parcial, 4 entrada inválida ou limite excedido sem resultado utilizável. Documentar detalhes e testar.

## Requisitos
R01: validar existência, formato real (magic/estrutura) e legibilidade. Identificar SHA-256 do artefato, tamanho, manifest, classe major/minor e layout. Aceitar .class isolado, JAR padrão e Spring Boot executable JAR (BOOT-INF/classes); bibliotecas aninhadas BOOT-INF/lib inventariadas por padrão, analisadas opcionalmente dentro de limites. Não extrair arquivos para caminhos vindos do ZIP.
R02: multi-release JAR: se manifest Multi-Release=true, selecionar por classe a variante válida mais alta <= target-java, nunca misturar silenciosamente versões; registrar origem. Se não houver sinalizador, entradas versionadas não substituem base. Duplicatas de identidade precisam de diagnóstico; não escolher arbitrariamente. Declarar WAR, AAR, módulos especiais e formatos não cobertos, sem prometer suporte.
R03: inventariar classes, superclasses, interfaces, modificadores, campos, métodos (nome + descriptor), assinaturas genéricas, anotações declaradas, exceções e atributos disponíveis. Classes sem fonte/linhas permanecem analisáveis. Não inferir nomes locais ausentes.
R04: coletar referências de tipos e chamadas a partir de instruções (incluindo opcode, owner, name, descriptor, índice lógico e linha opcional). Classificar edges DIRECT_REFERENCE, VIRTUAL_REFERENCE, INTERFACE_REFERENCE, DYNAMIC_SITE, UNRESOLVED. Não confundir destino simbólico com alvo real em runtime; registrar bootstrap de invokedynamic quando representável; não inventar resolução de reflexão ou DI. Construir grafo direcionado de referências de chamadas, incluindo nós externos não resolvidos.
R05: detectar anotações Spring MVC/WebFlux conhecidas por descriptor; combinar caminhos de classe e método, aliases value/path, arrays, métodos HTTP, condições consumes/produces/params/headers quando disponíveis. RequestMapping sem method => ANY. Mapeamento vazio => caminho vazio relativo, não desconhecido. Conflitos de alias, anotações compostas customizadas, herança, placeholders e rotas programáticas devem ter diagnósticos; não afirmar cobertura sem implementar. Distinguir mapping declarado de URL efetivamente exposta em runtime; não incluir context path adivinhado. Preservar evidência por método.
R06: inventário de dependências: entradas de libs, META-INF/maven/**/pom.properties, manifest, referências externas. Coordenadas e versões só quando declaradas; inferência por nome de arquivo fica marcada. Não atribuir CVEs no MVP.
R07: indicadores de negócio: chamadas JDBC/JPA, strings SQL e anotações transacionais observáveis; associar somente evidência estática, sem afirmar regra de negócio ou query real executada. Redigir valores sensíveis e nunca exportar todos os literais por padrão. Não implementar busca de credenciais.
R08: relatórios JSON versionado, Markdown com resumo/inventário/limitações e GraphML válido com IDs determinísticos, nós e edges explícitos, caracteres escapados. Relatórios não devem carregar scripts ou HTML ativo. Nenhuma rede necessária para gerar relatórios.

## Modelo de evidência (exemplo sintético, não saída testada)
```json
{"schemaVersion":"1.0","artifact":{"sha256":"<sha256 calculado>","fileName":"fixture.jar"},"findings":[{"id":"<id deterministico>","kind":"DECLARED_ENDPOINT","status":"OBSERVED","subject":"com.example.OrderController#find(Ljava/lang/String;)Ljava/lang/String;","value":{"httpMethod":"GET","path":"/orders/{id}"},"evidence":[{"entry":"BOOT-INF/classes/com/example/OrderController.class","className":"com.example.OrderController","methodName":"find","descriptor":"(Ljava/lang/String;)Ljava/lang/String;","sourceLine":null,"instructionOrdinal":null,"source":"CLASSFILE_ANNOTATION"}],"limitations":["Runtime routing not verified"]}],"diagnostics":[]}
```
OBSERVED = diretamente lido; INFERRED = deduzido com método e evidências; VERIFIED = confirmado por teste independente conhecido (não execução de alvo no analisador); UNKNOWN = indisponível. Campos opcionais nulos em vez de zeros inventados. IDs não dependem de ordem de varredura; definir canonicalização em documentação.

## Limites iniciais propostos (configuráveis, documentar)
Entrada 256 MiB, 25.000 entradas por arquivo (cada biblioteca aninhada conta à parte), 16 MiB por .class/entrada materializada (libs com limite separado até 64 MiB), 512 MiB descompactados cumulativos, profundidade de nested JAR <= 1, 60 s de orçamento cooperativo por análise. Medir bytes reais ao ler, não confiar apenas em ZIP metadata. Limites de tamanho e contagem são obrigatórios; timeout cooperativo não é sandbox nem garantia de interrupção de parser. Sem path traversal, sem seguir symlinks em saídas. Falhas recuperáveis isoladas por entrada e reportadas. Limite de logs, número de achados e tamanho da saída. Não usar fixtures gigantes para provar limites: configurar valores pequenos em testes.
