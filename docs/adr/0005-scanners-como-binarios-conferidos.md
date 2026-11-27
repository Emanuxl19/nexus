# 0005. Gitleaks e OSV-Scanner como binários conferidos por checksum, fora do Maven

Data: 27/11/2026. Estado: aceita.

## Contexto

Faltavam duas verificações: segredos no histórico e vulnerabilidades conhecidas nas dependências. Para a segunda, a
opção mais comum em projetos Maven é o OWASP Dependency-Check, que baixa a base NVD inteira e na prática exige uma
chave de API. O projeto tem a regra de não instalar nada globalmente e de não usar ferramenta externa sem conferir a
procedência.

## Decisão

Gitleaks para segredos e OSV-Scanner para dependências. Os dois são um binário único, baixado do release oficial no
GitHub e usado só se o SHA-256 bater com o arquivo de checksums do release. Na máquina local ficam em `.tools/`, fora
do Git, e rodam por `scripts/security-scan.ps1`. No CI, o job `security-scan` baixa as versões de Linux e confere
contra um SHA-256 gravado no workflow.

## Consequências

- As duas verificações ficam fora do `mvn verify`. Localmente dependem de alguém chamar o script; o CI as roda em todo
  push.
- Trocar de versão é manual: é preciso atualizar versão e checksum no workflow.
- O OSV-Scanner envia nome e versão das dependências ao serviço osv.dev. São dependências públicas.
- A conferência por checksum protege contra download corrompido ou adulterado no caminho, não contra um release
  oficial comprometido.
- Falsos positivos do Gitleaks são liberados em `.gitleaks.toml`, por caminho e valor exato, com a justificativa.
