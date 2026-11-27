# Roadmap de desenvolvimento

## NEXUS (prioridade 1)
- M0: inspeção ambiente, versões e licenças, Maven, CLI mínima, fixture e CI planejada.
- M1: validação/hash, archive reader limitado, ASM inventário, JSON e teste vertical.
- M2: layout Boot/nested inventory, multi-release, dependências, referências de chamadas e grafo.
- M3: endpoints declarados e indicadores técnicos, diagnósticos, evidências, Markdown e GraphML.
- M4: hardening de arquivos, revisão, smoke tests, documentação e release local v0.1.
- v0.2: visualização de código decompilado opcional (Vineflower/CFR), comparação entre versões, suporte de anotações compostas, análise de fluxo com SootUp após avaliar dependências.
- v0.3: plugins de análise, interface MCP de leitura, síntese opcional por LLM local com evidências.
- Posterior: Android, JS/Electron e PE/ELF, cada formato com estratégia e fixtures próprias. CUDA só com gargalo paralelo demonstrado; Vulkan só para visualização que justifique GPU.

## HYDRA (prioridade 2, outro repositório)
Motor de extração de páginas públicas/autorizadas com Java/Jsoup/Playwright, schema JSON, roteamento HTTP vs navegador, fila, limites por domínio, cache, deduplicação, recuperação de seletores e exportação. Respeitar permissões, controle de acesso e limites do serviço. Firecrawl, Crawl4AI e Crawlee como referências conceituais. Não implementar agora.

## CERBERUS (prioridade 3, outro repositório)
Gateway de segurança para agentes, com controle de permissões, aprovação de ações sensíveis, auditoria, redaction, limites de execução, isolamento e observabilidade. Integrações MCP somente quando contratos estiverem estáveis. Não implementar agora.

## Integração futura
HYDRA produz documentos; NEXUS produz análise de artefatos; CERBERUS medeia acesso a ferramentas. Cada produto funciona sozinho; sem dependência circular. Interoperabilidade por esquemas versionados, não por banco compartilhado.
