# Pesquisa técnica e Skills para Claude Code

Consulta web: 25–26/11/2026. Links de documentação e repositórios identificados; nenhum código de terceiros foi executado ou auditado integralmente. Revalidar disponibilidade, versão, licença e caminhos na instalação. Skills orientam o agente, bibliotecas implementam o produto; não confundir.

## Skills externas — ordem de adoção

| Repositório | Utilidade | Adoção |
|---|---|---|
| https://github.com/obra/superpowers | Planejamento, TDD, debugging, revisão e verificação | Prioridade alta. Selecionar writing-plans, test-driven-development, systematic-debugging, verification-before-completion e requesting-code-review se presentes. |
| https://github.com/decebals/claude-code-java | Revisão Java, qualidade e Maven | Prioridade alta. java-code-review e outras pertinentes após conferir diretórios. |
| https://github.com/aicodeking/leanrea | Metodologia leve de análise com ferramentas locais | Opcional, referência de arquitetura; copiar apenas após revisão. Pasta leanrea/ documentada. |
| https://github.com/emiluzelac/universal-reverse-engineering | Separação de observação, inferência e validação | Opcional, maturidade não avaliada; pasta reverse-engineering/ documentada. |
| https://github.com/anthropics/skills | Exemplos oficiais de Agent Skills | Consultar skill-creator; mcp-builder apenas para fase futura. |
| https://github.com/morluto/rea | Referência para integração de ferramentas de RE | Estudar desenho, não ativar MCP no MVP. |

Não instalar todas: começar por Superpowers e Java, preferindo as Skills locais NEXUS para o domínio. Não instalar REA e leanrea simultaneamente. A alegação de desempenho do leanrea é do autor, não uma comparação reproduzida aqui. O repositório reverse-skill citado anteriormente não foi identificado com segurança como o mesmo do post original; não presumir autoria nem instalar um fork homônimo.

## Download e ativação manual (Windows)
Na raiz do projeto, execute `powershell -NoProfile -File .\scripts\baixar-referencias.ps1` se estiver de acordo com os downloads. O script clona somente referências em `.vendor/refs`, não executa código de terceiros, não instala plugins ou pacotes. O Git pode exigir conectividade e autenticação dependendo da rede. Revise o commit registrado em `.vendor/refs/COMMITS.txt`, os arquivos LICENSE, SKILL.md, referências, scripts e hooks. Verifique também instruções embutidas e dependências transitivas. Só depois copie diretórios selecionados para `.claude/skills/`, sem sobrescrever existentes. Exemplos (após aprovação):

```powershell
Copy-Item -Recurse .vendor/refs/superpowers/skills/test-driven-development .claude/skills/
Copy-Item -Recurse .vendor/refs/superpowers/skills/systematic-debugging .claude/skills/
Copy-Item -Recurse .vendor/refs/superpowers/skills/verification-before-completion .claude/skills/
Copy-Item -Recurse .vendor/refs/claude-code-java/skills/java-code-review .claude/skills/
```
Os exemplos pressupõem que a pasta de destino não existe. O plugin oficial Superpowers é alternativa à cópia avulsa (mais apropriado se as Skills referenciam outras pelo namespace); use o procedimento atual do README após revisão e autorização. Se uma Skill tiver dependências internas, prefira instalação oficial revisada ou não a habilite. Não execute `npx` ou scripts remotos de instalação por padrão. Reinicie Claude Code e confira se as Skills aparecem. As Skills próprias já estão prontas em `.claude/skills/`.

## Documentação primária
- Claude Code Skills: https://code.claude.com/docs/en/skills
- Subagents: https://code.claude.com/docs/en/sub-agents
- CLAUDE.md: https://code.claude.com/docs/en/memory
- Agent Skills: https://agentskills.io/
- JVMS Java 21, capítulo 4: https://docs.oracle.com/javase/specs/jvms/se21/html/jvms-4.html
- JAR specification (multi-release): https://docs.oracle.com/en/java/javase/21/docs/specs/jar/jar.html
- ASM ClassReader: https://asm.ow2.io/javadoc/org/objectweb/asm/ClassReader.html
- ASM: https://asm.ow2.io/
- Spring Boot nested JAR: https://docs.spring.io/spring-boot/specification/executable-jar/nested-jars.html
- Spring MVC request mappings: https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-requestmapping.html
- Picocli: https://picocli.info/quick-guide.html

## Referências de implementação (não instalar como Skills)
- https://github.com/Vineflower/vineflower — decompilação opcional v0.2.
- https://github.com/leibnitz27/cfr — alternativa de decompilação; https://www.benf.org/other/cfr/api/.
- https://github.com/classgraph/classgraph — referência de descoberta de classes; avaliar apenas se necessário.
- https://github.com/soot-oss/SootUp — análise estática avançada, grafos e fluxo; posterior.
- https://github.com/remkop/picocli — CLI.

Registre em docs/IMPLEMENTATION_STATUS.md quais fontes realmente foram consultadas durante implementação. Não copiar implementação de terceiros sem cumprir licença; referências de projeto não são automaticamente dependências.
