# Estratégia de testes

Os casos de aceite (T01 a T18) estão em `03_TESTES_E_ACEITE.md`. Os números medidos e o histórico de cada gate estão
em `QUALITY_GATE.md`. Este documento explica que técnica responde a que pergunta, e qual usar ao mudar o código.

## Princípios

- **O alvo nunca roda.** As fixtures são compiladas de `src/test/java/fixtures` e lidas de volta como bytes; os testes
  não referenciam essas classes, então a JVM de teste não as carrega.
- **Arquivos hostis são montados em código.** `JarBuilder` monta ZIPs com data fixa, e o `ClassWriter` do ASM monta
  classes que nenhum compilador gera. Não há binário privado no repositório. Os únicos binários versionados são as
  sementes de fuzzing, geradas a partir das próprias fixtures.
- **Todo teste de entrada ruim termina em um diagnóstico nomeado.** Conferir só que "não lançou exceção" não basta: o
  teste afirma o código do diagnóstico, a entrada apontada e se o resultado ficou parcial.
- **Determinismo.** Nada depende de relógio, fuso, ordem de varredura ou caminho absoluto.

## Camadas

| Camada | Pergunta que responde | Onde | Quando roda |
|---|---|---|---|
| Testes unitários e de componente | O comportamento descrito acontece? | `src/test/java/dev/nexus/*Test.java` | `mvn verify`, CI |
| Testes de integração | O JAR empacotado funciona como processo, com os códigos de saída certos? | `NexusJarIT` | `mvn verify`, CI |
| Regras de arquitetura | Alguma dependência proibida ou API perigosa entrou? | `ArchitectureTest` | `mvn verify`, CI |
| Cobertura mínima | Algum código novo ficou sem teste que o execute? | JaCoCo, limites no `pom.xml` | `mvn verify`, CI |
| Análise estática | Há padrão de defeito ou de segurança conhecido? | SpotBugs com FindSecBugs | `mvn verify`, CI |
| Mutation testing | Os testes notariam se esta linha fizesse outra coisa? | PIT, perfil `mutation` | Sob demanda |
| Conferência independente | O resultado bate com uma segunda derivação, feita por outro caminho? | `NexusJarIT.inheritedTargetsOfTheSelfAnalysis...` | Todo `verify`, sobre o próprio JAR do NEXUS |
| Fuzzing | Existe entrada que ninguém pensou em escrever e que quebra uma garantia? | `HostileInputFuzzTest`, `scripts/fuzz.ps1` | Sementes em todo `verify`; mutação semanal no CI (`Deep Checks`) e sob demanda |
| Segredos e dependências | Vazou credencial? Alguma dependência tem vulnerabilidade conhecida? | Gitleaks, OSV-Scanner | CI, `scripts/security-scan.ps1` |
| Revisão independente | Um leitor sem o contexto de quem escreveu acha defeito? | agente `code-reviewer` | Ao fim de cada bloco de mudanças |

## O que cada técnica achou neste projeto

A lista serve para calibrar a confiança em cada camada. Nenhuma delas cobre o que a outra achou.

| Técnica | Defeito |
|---|---|
| Rodar o build duas vezes | Teste intermitente: entradas de ZIP com a hora do relógio |
| SpotBugs | Records que guardavam a coleção recebida em vez de uma cópia |
| Teste de entrada malformada | Diagnóstico de versão de classe não suportada que nunca era emitido |
| Revisão independente | Conteúdo de entrada-diretório fora do limite de bytes; contagem ZIP64 sem diagnóstico |
| Mutation testing | Nenhum teste conferia tipos referenciados, ordinais, modificadores, a contagem de bytes das entradas puladas nem o conteúdo dos três relatórios |
| Fuzzing | `AssertionError` do ASM que escapava do parser e derrubava a análise inteira |

A cobertura de linhas estava em 97% nos dois pacotes de parser quando o PIT mostrou 75 mutantes vivos e quando o
fuzzing achou a exceção não tratada. Cobertura mede o que foi executado, não o que foi conferido.

## Ao mudar o código

| Mudança | O que fazer |
|---|---|
| Qualquer alteração de comportamento | Escrever o teste antes e vê-lo falhar; rodar `mvn clean verify` |
| Código em `archive` ou `bytecode` | Além do acima: rodar o PIT e 60 segundos de fuzzing no alvo afetado |
| Código em outro pacote | Além do primeiro item: rodar o PIT só no pacote, com `"-DtargetClasses=dev.nexus.<pacote>.*"` |
| Formato de um relatório | Regerar os arquivos de referência com `-Dnexus.golden.update=true`, ler o diff e commitá-los junto |
| Novo ramo que pula ou corta uma entrada | Teste em `ByteAccountingTest` com conteúdo dentro da entrada pulada, e teste que afirma o diagnóstico |
| Novo record com coleção | Acrescentá-lo a `ImmutabilityTest.everyRecordWithACollectionIsDetachedFromItsSources` |
| Novo pacote ou nova dependência entre pacotes | Rever as regras de `ArchitectureTest` |
| Nova dependência | Conferir licença e versão; rodar `scripts/security-scan.ps1` |
| Achado de fuzzing | Guardar a entrada como semente com nome descritivo e escrever um teste que monte o caso à mão |

## Regras do ratchet

Os limites de cobertura (`coverage.line.minimum`, `coverage.branch.minimum`) e de mutantes mortos (`mutationThreshold`)
só sobem. Um limite não é reduzido para um build passar, um teste não é removido para um build passar, e uma supressão
de ferramenta só entra com justificativa escrita ao lado, como as duas de `.gitleaks.toml`.

## Lacunas conhecidas

- O PIT cobre o projeto inteiro, mas leva cerca de 16 minutos localmente (8 no CI); roda uma vez por semana no workflow `Deep Checks` e sob demanda, não a cada push.
- A conferência do diretório central contra as entradas lidas só é exercitada pelo alvo de fuzzing que grava em
  disco, que é lento.
- O CI roda em Linux (JDK 21 e 25) e em Windows (JDK 21). Não há CI em macOS.
- Não há medição de desempenho.
