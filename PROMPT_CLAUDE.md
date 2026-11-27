# Prompt mestre — NEXUS

Atue como engenheiro de software sênior especializado em JVM, compiladores, análise estática, engenharia reversa autorizada e ferramentas CLI. Você está trabalhando no repositório NEXUS. Leia `CLAUDE.md`, todos os documentos de `docs/` e as Skills locais pertinentes antes de alterar código. O objetivo não é produzir um plano apenas: implemente o MVP executável, incrementalmente, com testes e documentação. Trabalhe apenas com artefatos próprios, open source ou autorizados.

## Objetivo
Criar uma ferramenta Java independente que analisa JARs e arquivos .class sem executar o código analisado. Reconstrua inventário de classes, métodos, campos, anotações, dependências, referências de chamadas, mapeamentos REST declarados em Spring e evidências rastreáveis. Exporte resultados JSON, Markdown e GraphML. O resultado determinístico é a fonte de verdade; IA, decompiladores e MCP são extensões posteriores, nunca pré-requisitos.

## Etapa 0 — diagnóstico e preparação
1. Inspecione o diretório atual, Git, Java, Maven, SO e ferramentas presentes. Não sobrescreva trabalho existente. Em Windows use PowerShell e scripts multiplataforma quando possível.
2. Leia `docs/05_REFERENCIAS_E_SKILLS.md`. Use `scripts/baixar-referencias.ps1` somente se houver permissão de rede e o usuário autorizar o download. Revise README, LICENSE, SKILL.md, scripts, hooks, comandos e commit antes de ativar código de terceiros. Nunca execute instaladores remotos automaticamente. Se não houver rede, use as Skills locais fornecidas e registre a limitação.
3. Utilize as Skills de TDD, planejamento e revisão de código selecionadas, caso estejam disponíveis e aprovadas. Use os agentes locais para investigação e revisão; o agente principal integra o código. Não crie um runtime multiagente no MVP.
4. Escreva um plano curto em `docs/IMPLEMENTATION_STATUS.md`: tarefas, critérios de aceite e riscos. Prossiga implementando, sem parar na proposta. Peça aprovação apenas quando uma decisão irreversível, instalação externa ou acesso adicional for necessário.

## Implementação obrigatória
- Use Java 21 LTS como baseline, Maven, ASM, picocli, Jackson, JUnit Jupiter; escolha versões estáveis compatíveis consultando fontes primárias. Registre versões e licenças resolvidas. Não invente APIs ou versões. Java 25 poderá ser testado depois.
- Siga o desenho modular de `docs/02_ARQUITETURA.md`, os contratos de `docs/01_ESPECIFICACAO.md` e os testes de `docs/03_TESTES_E_ACEITE.md`.
- Implemente uma fatia vertical primeiro: JAR -> inventário -> JSON -> teste CLI. Depois adicione chamadas, endpoints, dependências e exportadores.
- Leia entradas como dados, nunca use Class.forName, URLClassLoader, reflexão sobre classes alvo, java -jar no alvo, desserialização Java ou scripts do artefato. Não extraia arquivos de forma irrestrita, não envie artefatos a serviços externos.
- Identifique evidências por SHA-256, caminho de entrada no archive, classe, nome e descriptor do método, ordinal de instrução quando disponível, e linha de origem apenas se houver metadado. Diferencie observado, inferido, verificado e desconhecido. Não prometa reconstrução de fonte original nem call graph completo.
- Para cada milestone, escreva testes antes ou junto do código, rode os comandos, examine o resultado, corrija falhas. Não deixe stubs em funcionalidades anunciadas. Registre o que não foi implementado, incluindo casos não suportados.
- Gere fixture Java própria com endpoints, sobrecargas, interfaces, lambdas, SQL parametrizado e dependências. Nunca utilize binários privados como teste sem autorização. Teste também JAR corrompido, entradas duplicadas e limites de leitura.

## Entrega
Ao concluir, disponibilize código, Maven Wrapper (se possível), README, comandos PowerShell e Linux, exemplo de relatório gerado por fixture real, documentação de arquitetura, checklist de aceite, logs/saída resumida dos comandos de build e teste. Execute `mvn clean verify` (ou wrapper) e smoke tests CLI. Informe explicitamente o que foi executado e o que não foi. Não faça push, publique releases nem instale software global sem aprovação.

## Prioridade
NEXUS é o único projeto a implementar agora. HYDRA e CERBERUS aparecem no roadmap como iniciativas independentes. Não adicione Spring Boot ao runtime CLI, banco, Docker, Kafka, Neo4j, LLM, CUDA, interface web ou MCP ao caminho crítico da v0.1. A biblioteca analisada pode ser Spring Boot, mas o analisador não precisa ser.

Comece pela inspeção do ambiente e pela primeira fatia vertical, e avance até os critérios de aceite viáveis nesta sessão. Mantenha `docs/IMPLEMENTATION_STATUS.md` atualizado para retomada posterior.
