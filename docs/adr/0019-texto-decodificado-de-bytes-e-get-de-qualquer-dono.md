# 0019. Texto decodificado de bytes e `get(Object)` de qualquer dono

Data: 29/11/2026. Estado: aceita. Estende o [0018](0018-split-e-fontes-de-upload.md).

## Contexto

Dois conjuntos independentes (Security Shepherd e WebGoat de 2016) perdiam um caso cada, com o mesmo desenho: o valor
de um cookie passava por um decodificador base64 e virava texto com `new String(byte[], "UTF-8")`. O quinto conjunto
(WebGoat atual) perdeu um caso em que o valor vinha de `JwsHeader.get("kid")`, um mapa de uma biblioteca.

## Decisão

- `new String(bytes, ...)`: quando o valor vem de um `NEW java/lang/String`, o analisador procura o construtor que
  inicializa aquele objeto e segue só o primeiro argumento (os bytes). Charset e deslocamentos não são valores do texto.
- Decodificadores `Base64.decodeBase64` (Commons Codec), `java.util.Base64$Decoder.decode` e
  `sun.misc.BASE64Decoder.decodeBuffer` repassam todos os argumentos ao resultado. `String.getBytes` e
  `String.toCharArray` repassam o receptor.
- Qualquer chamada `get` com descritor `(Ljava/lang/Object;)Ljava/lang/Object;` é leitura de contêiner do receptor,
  seja qual for o dono. É a assinatura de `Map.get`; o dono estático costuma ser um subtipo de `Map` de uma biblioteca.

## Consequências

- Security Shepherd 13 → 14 de 14, WebGoat de 2016 16 → 17 de 17, WebGoat atual 13 → 14 de 14. Falsos positivos
  inalterados; Benchmark e Juliet inalterados.
- **Risco:** `get(Object)Object` em objetos que não são mapas (caches, referências) propaga a origem do receptor;
  se o receptor for limpo, o resultado é limpo, então o risco é de acusar a mais quando o receptor está contaminado.
- Os três conjuntos reais passam a ser de ajuste (ver `docs/AVALIACAO_SQLI.md`).

## Revisão independente (29/11/2026)

Revisor só de leitura, sem ver as conclusões do autor. Dois achados confirmados e corrigidos com teste:

- **`get` estático:** a regra de `get(Object)Object` valia também para `INVOKESTATIC`, que não tem receptor; o analisador
  lia um valor qualquer da pilha (falso positivo, ou `ArrayIndexOutOfBounds` e o método inteiro ignorado). Agora a regra
  exclui chamadas estáticas. Testes: um `get` estático com `Statement` embaixo, e um sem nada embaixo.
- **Custo de `new String`:** cada visita a um `NEW String` varria todas as instruções. Agora os argumentos dos
  construtores são indexados uma vez por método.

Sem defeito: ligação do construtor ao `NEW` (DUP, vários `NEW`, argumentos `long` e `double`), receptor limpo continua
limpo, charset fora dos fragmentos. Limite anotado: um parâmetro `byte[]` nunca é fonte, então `new String(parametroBytes)`
não propaga parâmetro.
