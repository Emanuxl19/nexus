# 0011. Decompilação opcional com Vineflower, isolada em um pacote

Data: 27/11/2026. Estado: aceita. Abre uma exceção documentada ao
[0001](0001-nunca-executar-o-artefato.md).

## Contexto

O roteiro da v0.2 previa uma visão de código decompilado. Isso exige uma biblioteca de terceiros que processa
exatamente os bytes não confiáveis, num projeto cuja promessa central é não carregar nem executar o artefato.

Candidatos avaliados no Maven Central e por análise estática dos próprios JARs com o NEXUS:

| | Vineflower 1.12.0 | CFR 0.152 |
|---|---|---|
| Licença | Apache 2.0 | MIT |
| Último release | abril de 2026 | dezembro de 2021 |
| Tamanho | 1,2 MB (`slim`) | 2,1 MB |
| Dependências transitivas | nenhuma | nenhuma |
| Processo externo, desserialização | nenhuma referência | nenhuma referência |

No Vineflower, a leitura do código mostrou: `ClasspathHelper` carrega classes do JDK pelo nome que aparece no
bytecode (`new ClassLoader(null) {}.loadClass(nome)`), sem inicializá-las; plugins próprios são procurados por
`ServiceLoader`; o limite de tempo interno usa `Thread.stop()`, que o Java 21 não executa mais.

Opções apresentadas ao mantenedor: (1) Vineflower dentro do JAR, isolado e opcional; (2) módulo Maven separado;
(3) não incluir. Foi escolhida a (1).

## Decisão

- Dependência `org.vineflower:vineflower:1.12.0`, classificador `slim`, usada só em `dev.nexus.decompile`.
- `ArchitectureTest` verifica que só esse pacote depende do Vineflower, que o pipeline de análise não depende
  desse pacote e que ele só conhece `infrastructure`.
- O comando `decompile` decompila apenas as classes nomeadas (até 50), nunca o artefato inteiro.
- Os bytes vêm de `ClassFileCollector`, pelo mesmo `ArchiveScanner` e pelos mesmos limites da análise. A
  biblioteca trabalha em memória e não abre nem grava arquivos.
- Opções fixas do Vineflower: uma thread, sem limite de tempo interno, sem ler o JDK em execução como contexto,
  sem despejar bytecode ou exceção no texto, sem mensagens de log.
- `DecompileService` roda cada classe numa thread daemon com prazo; qualquer erro vira `DECOMPILE_FAILED`; depois
  de um `DECOMPILE_TIMED_OUT` nenhuma outra classe é iniciada.
- Todo arquivo gerado começa dizendo que é uma reconstrução e que não é redigido.
- Versões de classes em `META-INF/versions` não são decompiladas; só a classe base.

## Consequências

- A afirmação "nenhuma classe é carregada a partir de dado analisado" passa a ter uma exceção: classes do JDK,
  por nome, sem inicialização, e só durante `decompile`. Os demais comandos não mudam.
- Falta de memória durante a decompilação não é contida e derruba o processo.
- O texto decompilado expõe todas as strings da classe; a redação dos relatórios não se aplica a ele.
- O JAR foi de 3,0 MB para 4,3 MB, e há uma dependência a mais para acompanhar.
- Se o isolamento por pacote se mostrar insuficiente, o pacote pode virar um módulo separado sem mudar o restante.
