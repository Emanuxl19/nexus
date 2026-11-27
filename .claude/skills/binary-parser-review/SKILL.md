---
name: binary-parser-review
description: Lista de verificação para revisar código do NEXUS que lê CLASS, ZIP ou JAR (pacotes archive e bytecode). Usar ao alterar ou revisar ArchiveScanner, ZipStructure, BoundedReader, LayoutResolver ou ClassFileParser.
---

# Revisão de parser binário

Aplique cada item ao código alterado e registre, para cada um, se foi verificado, onde, e o teste que o cobre.

1. Assinaturas, offsets e comprimentos: lidos como unsigned, na ordem de bytes correta, com checagem de overflow
   antes de somar, alocar ou indexar.
2. Valores declarados pelo arquivo (tamanhos, contagens, offsets) nunca são usados sem conferência com o que foi
   realmente lido.
3. Limites aplicados antes da alocação: bytes por entrada, total descompactado, número de entradas, profundidade de
   aninhamento, tempo. Bytes drenados de entradas ignoradas também contam.
4. Estrutura truncada ou inconsistente vira diagnóstico explícito e resultado parcial ou rejeitado, nunca resultado
   completo.
5. Nenhuma classe analisada é carregada ou executada; nada é extraído para o disco.
6. Leitura em streaming, com recursos fechados em todos os caminhos.
7. Política de duplicatas e de multi-release é determinística e está coberta por teste.
8. Todo corte de saída (achados, arestas, diagnósticos) é sinalizado.
9. Toda correção de defeito ganha um teste de regressão em `ReviewRegressionTest` ou na classe do tema.

Referências para conferir comportamento: JVMS capítulo 4, especificação JAR e APPNOTE do ZIP. Não use exemplos
sintéticos como única fonte.
