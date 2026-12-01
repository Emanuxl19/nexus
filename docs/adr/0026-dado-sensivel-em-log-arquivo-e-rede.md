# 0026. Dado sensível em log, arquivo e rede

Data: 01/12/2026. Estado: proposta, sem implementação. Quarta etapa do roteiro do ADR 0020, a de menor confiança.

## Contexto

As etapas anteriores olham o caminho **de entrada**: um valor de fora chega a uma chamada perigosa. Esta olha o caminho **de saída**: um
valor sensível (senha, token, chave, número de documento) sai do programa por um destino que não devia carregá-lo: um log (CWE-532),
um arquivo ou banco em texto aberto (CWE-312), uma resposta ou uma requisição sem proteção (CWE-319 e CWE-200).

O motor de fluxo já sabe seguir um valor de uma fonte a um destino; o que muda é **o que conta como fonte** e **o que conta como destino**.

## O que o levantamento nos projetos que já tenho mostrou

Procurei, no fonte dos cinco projetos rotulados (Security Shepherd, WebGoat, `java-sec-code`, `dvja`, `kafdrop`), chamadas de log em que o
valor registrado é um nome sensível:

- Texto de log que **cita** a palavra (`log.debug("User is SSO user, can't login with password!")`): 168 linhas só no Shepherd. Não é vazamento:
  é uma frase. Uma regra por nome de variável ou de texto teria quase só falso positivo.
- Log que registra **o valor** de uma variável de nome sensível: poucas ocorrências, quase todas no Shepherd
  (`log.debug("csrfToken Submitted - " + csrfToken)` em quatro desafios de CSRF). Nos outros quatro projetos, nenhuma.

Conclusão do levantamento: **não há dado rotulado por terceiros** (o Benchmark e o Juliet não têm esta classe em Java) e **quase não há casos**
nos projetos disponíveis. A medida seria feita sobre um punhado de ocorrências lidas por um só leitor.

## Decisão proposta (estreita)

Fonte **por valor**, não por nome de variável: uma leitura de entrada ou de configuração cujo argumento constante tem nome sensível, por exemplo
`request.getParameter("password")`, `getHeader("Authorization")`, `Properties.getProperty("db.password")`, `System.getenv("API_KEY")`,
`Cookie.getName().equals("token")`. A lista de nomes (senha, segredo, token, chave de API, credencial, autorização, cartão, CPF) é pequena,
declarada e configurável, como as regras de fluxo do ADR 0020.

| Destino | Família | Achado |
|---|---|---|
| `java.util.logging.Logger`, `org.slf4j.Logger`, `org.apache.logging.log4j.Logger`, `commons-logging`, `System.out/err.print*` | `LOG` | `SENSITIVE_DATA_EXPOSURE_CANDIDATE` |
| `Writer`/`Files.write` para arquivo, `HttpServletResponse.getWriter()` (eco ao cliente) | adiados | fora do primeiro corte |

O achado só existe se **ao menos uma das origens do valor** for de fonte sensível: um valor externo qualquer chegando a um log (CWE-117) não é
esta classe e fica de fora. Status `INFERRED`, com os limites no próprio achado: o nome do campo não prova que o valor é um segredo, e uma
máscara ou um resumo aplicados antes do log não são avaliados.

## Fora de escopo do primeiro corte

Heurística por nome de **variável local ou campo** (é a fonte dos falsos positivos do levantamento), arquivos e respostas, objetos inteiros
(`log.info(user)` onde `user.toString()` inclui a senha), `printStackTrace`, e dado sensível vindo do banco.

## Como medir

Não há conjunto rotulado por terceiros. A medida é a de sempre: leitor às cegas sobre os projetos disponíveis, mais **um projeto novo** escolhido
por ter registro de login ou de pagamento. Sem número de acerto confiável: o que se pode publicar é "dos N pontos em que o leitor viu um valor
sensível ir a um log, o NEXUS achou K, e acusou M que o leitor considerou seguros", com N pequeno e dito.

## Critérios de aceite

| ID | Critério | Verificação |
|---|---|---|
| A01 | Um valor lido por um nome sensível que chega a um destino de log é achado; um valor lido por outro nome, ou um texto que cita a palavra, não | testes com bytecode gerado |
| A02 | Um valor externo que não é de nome sensível, ao chegar a um log, não gera este achado | teste |
| A03 | SQL, caminho, SSRF, comando e criptografia inalterados em todos os conjuntos | `measure-all.sh` antes e depois |
| A04 | Medida em leitor às cegas publicada com N, K e M, e com a ressalva de que N é pequeno | `docs/AVALIACAO_DADO_SENSIVEL.md` |
| A05 | Esteira: revisão independente de leitura, PIT e gate | execução |

## Pergunta em aberto, para quem decide

Vale implementar com tão pouco dado para medir? O ganho é uma classe de achado nova e de alto valor para quem audita registros; o custo é
publicar um número sem base estatística. A alternativa é deixar este ADR como proposta e passar a listas e mapas no motor.
