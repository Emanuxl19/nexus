# 0027. Listas e mapas com estado conhecido

Data: 01/12/2026. Estado: proposta (a ser aceita depois da medição). Segue os ADR 0023 e 0024.

## Contexto

Ler um elemento de uma lista ou de um mapa (`list.get(i)`, `map.get(chave)`) toma, hoje, a origem do próprio contêiner, e o que se guardou
nele não conta (ADR 0024: a tentativa de contar tudo o que foi guardado trouxe de volta os falsos positivos do Benchmark, porque a ordem
das escritas é desconhecida). No Benchmark isso é a maior causa de casos perdidos que sobra: dois idiomas, repetidos centenas de vezes.

```java
// lista: 275 casos
valuesList.add("safe"); valuesList.add(param); valuesList.add("moresafe");
valuesList.remove(0);
bar = valuesList.get(0);   // vulnerável: é o param      |  bar = valuesList.get(1);  // seguro: é "moresafe"

// mapa
map.put("keyA-9749", "a_Value"); map.put("keyB-9749", param); map.put("keyC", "another_Value");
bar = (String) map.get("keyB-9749");   // vulnerável: é o param
```

## Decisão

Simular o estado do contêiner **em linha reta**, só quando tudo é conhecido, e cair no comportamento atual em qualquer dúvida.

Uma leitura `List.get(índice constante)` ou `Map.get(chave constante)` toma a origem do elemento exato quando:

1. o contêiner foi criado no mesmo método, por `new ArrayList`, `new LinkedList` ou `new HashMap` (ou `LinkedHashMap`) sem argumentos, e é **uma única criação** (seguindo cópias e variáveis locais);
2. entre a criação e a leitura **não há desvio**: nenhum salto, nenhum `switch`, e nenhum rótulo alvo de salto, de qualquer ponto do método;
3. toda operação sobre o contêiner nesse trecho é uma destas: `add(Object)` (anexa), `remove(índice constante)` (retira), `put(chave constante, valor)` (guarda; a última escrita da chave vale),
   além de leituras inofensivas (`get`, `size`, `isEmpty`, `contains`, `containsKey`);
4. o contêiner **não escapa** nesse trecho: não é argumento de outra chamada, nem valor de `AASTORE`, `PUTFIELD` ou `PUTSTATIC`;
5. o índice existe no estado simulado, ou a chave foi guardada.

Se qualquer condição falha, a leitura toma a origem do contêiner como antes. Chave constante é um literal de texto; índice constante é um inteiro literal.

## Fora de escopo

`add(índice, valor)`, `set`, `addAll`, `remove(Object)`, `put` com chave que não é literal, `putAll`, iteradores, `Arrays.asList`, `List.of`, coleções vindas de
parâmetro, campo ou chamada, e laços. Também fica de fora o modelo de conteúdo do ADR 0024 para o contêiner que é o argumento do destino, que continua como está.

## Como medir sem se enganar

O Benchmark mostrou o idioma, então os números dele **são de ajuste**. O que prova que a regra não estraga é o que não deve mudar: Juliet, Shepherd, WebGoat,
`java-sec-code`, `dvja`, `kafdrop`, os exemplos do Struts e os controles de comando e caminho. O risco a vigiar é o de sempre: falso positivo que volta. A meta
é o Benchmark ganhar acerto **sem** perder a taxa de falso positivo de 0,0%.

## Critérios de aceite

| ID | Critério | Verificação |
|---|---|---|
| A01 | A lista do idioma acusa o elemento exato (`get(0)` sim, `get(1)` não) e o mapa acusa a chave exata (`put` repetida: vale a última) | testes com bytecode gerado |
| A02 | Cada condição que falha cai no comportamento antigo (desvio, escape, operação não suportada, índice ou chave fora do estado, criação dupla) | um teste por condição |
| A03 | Todos os conjuntos de antes inalterados, salvo o ganho declarado no Benchmark; falso positivo do Benchmark continua 0,0% | `measure-all.sh` antes e depois |
| A04 | Ganho e perda publicados, com o Benchmark marcado como de ajuste | `docs/AVALIACAO_SQLI.md` e `docs/AVALIACAO_CAMINHO.md` |
| A05 | Esteira: revisão independente de leitura, PIT e gate | execução |

## Resultado (01/12/2026)

Benchmark (conjunto de ajuste): SQL de 0,625 para 0,820 (acerto 62,5% para 82,0%), caminho de 0,602 para 0,782 e comando de 0,611 para 0,865, todos mantendo falso positivo 0,0%. Todos os outros conjuntos (Juliet, Shepherd, WebGoat, `java-sec-code`, `dvja`, `kafdrop`, petclinic, jpetstore) idênticos. A01 e A02 cumpridos por `KnownContainerTest`; A03 cumprido na medição acima.
Revisão independente (só leitura): duas falhas de solidez confirmadas e corrigidas com teste (um lambda que captura o contêiner agora é escape; `SWAP` e as variantes de `DUP` impedem o trecho de ser considerado reto), mais testes fracos reforçados. Limite aceito: cada leitura reanalisa o trecho desde a criação, então um inicializador muito longo com muitas leituras pode estourar o orçamento de passos e perder o método (falha fechada, sem falso positivo).
**Ressalva:** estes números são da versão anterior às duas correções da revisão independente (lambda que captura o contêiner e embaralhamento de pilha). Essas correções só deixam o modelo mais conservador, mas a medição completa depois delas **não foi repetida**: o sistema encerrou o processo por falta de memória. Está pendente.
