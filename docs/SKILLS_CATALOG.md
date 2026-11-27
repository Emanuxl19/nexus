# Catálogo de Skills do NEXUS

Skills ficam em `.claude/skills/`, no nível do projeto. Nada foi instalado em `~/.claude` nem via `npx`.

## Skills próprias

| Skill | Uso |
|---|---|
| `quality-pipeline` | Passo a passo da esteira; só roda com `/quality-pipeline` |
| `binary-parser-review` | Lista de verificação para `archive` e `bytecode` |

## Skills de terceiros

Origem: [decebals/claude-code-java](https://github.com/decebals/claude-code-java), licença MIT (cópia em
`.claude/skills/LICENSE-claude-code-java`). Instaladas em 26/11/2026 a partir do commit
`049043449da59b04dc8fa9967466b171be5e49a7` (30/10/2026). Só o `SKILL.md` de cada uma foi copiado, sem alteração.

| Skill | SHA-256 do `SKILL.md` |
|---|---|
| `java-code-review` | `ed3845faf5356d3b47f88f54676b1dc230b7507056774fd28a4c71aa38166fbb` |
| `test-quality` | `de26a9aac723e18c7ae6cf584d48cd1f106480f5e0bea465335f2cd02b1a5be9` |
| `security-audit` | `68c5def4ebe0200bdcd41d6160fc2dd7053b1f4af4e87a6e542e62c66ab2c9bc` |
| `architecture-review` | `cc9494aa2aa8e47bfa9ce9e7b6621199c078c6278c886c77867933ba668808c2` |
| `performance-smell-detection` | `30609ae4572c2cb89c1cbf341b240e50390a4c2c315dd4256bb8bfc4b865634c` |
| `maven-dependency-audit` | `2f102be346632285c055b0b89100e7433cc7007d79f1fe55cb25000dbc59de22` |
| `clean-code` | `3b341bc6c37917e3d33081871e9f378d7ba9dbe9abcc9497b5fbd4148529a1b6` |
| `solid-principles` | `18fb37875303a8d93bb59c35c3365884c4e0f84470c9d6948c1daea9b7538754` |

### O que a auditoria cobriu

- Os oito arquivos são Markdown puro: frontmatter só com `name`, `description` e `license`. Nenhum concede
  ferramentas, declara hooks ou configura MCP.
- Busca por comandos de rede, instalação, remoção, push e manipulação de credenciais: nada encontrado. As únicas URLs
  são links de documentação do AssertJ e do JUnit.
- Os scripts do repositório de origem (`scripts/*.sh`) e os templates de `settings.json` e MCP **não** foram
  executados nem copiados.
- A leitura foi por frontmatter e busca de padrões, não linha a linha das 3.700 linhas.

### Ressalvas de uso neste projeto

As regras do `CLAUDE.md` do NEXUS prevalecem sobre qualquer Skill.

- `test-quality` recomenda AssertJ. O NEXUS usa só as asserções do JUnit; não adicionar a dependência por causa da
  Skill.
- `maven-dependency-audit` e `security-audit` citam `mvn versions:use-latest-releases` e `versions:commit`, que
  reescrevem o `pom.xml`. Usar só os comandos de leitura (`display-dependency-updates`, `dependency:tree`,
  `dependency:analyze`) e pedir aprovação antes de alterar versões.
- `mvn dependency-check:check` baixa a base NVD; continua pendente de decisão (ver `docs/QUALITY_GATE.md`).
- `security-audit` é voltada a aplicações web. Para o NEXUS, o que vale é a parte de validação de entrada e de
  segredos; a lista específica do projeto está em `binary-parser-review`.

### Não instaladas, de propósito

`spring-boot-patterns`, `jpa-patterns`, `api-contract-review`, `concurrency-review`, `logging-patterns`,
`design-patterns`, `java-migration`, `git-commit`, `changelog-generator`, `issue-triage`: o NEXUS não tem Spring, JPA,
API HTTP, concorrência nem logging, e as demais não tratam de qualidade de código.

## Já disponíveis no ambiente

As Skills do Superpowers citadas na pesquisa (`brainstorming`, `writing-plans`, `test-driven-development`,
`systematic-debugging`, `subagent-driven-development`, `requesting-code-review`, `receiving-code-review`,
`verification-before-completion`) já estão instaladas na sua conta do Claude Code. Não foi preciso instalar.

## Como atualizar

O clone de auditoria fica em `.vendor/claude-code-java-audit` (ignorado pelo Git). Para atualizar: `git pull` ali,
revisar o diff dos `SKILL.md`, copiar de novo e atualizar o commit e os hashes desta página.
