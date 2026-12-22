# Buraco Armadilha (Fabric, Minecraft 26.3)

## Compilar
1. Instale o JDK 25.
2. Nesta pasta: `./gradlew build` (no Windows: `gradlew.bat build`). Precisa de internet.
3. Copie `build/libs/buraco-armadilha-1.0.0.jar` para a pasta `mods`, junto com o Fabric API 26.3.

## Jogar
- A chave (aba Ferramentas do criativo) cria um buraco 8 blocos à frente.
- Chegue perto: o buraco foge. Afaste-se mais de 24 blocos: ele se aproxima. Volte e pule.
- A saída é uma porta de carvalho em uma das quatro paredes, com uma escada até a superfície.
- Buracos naturais só aparecem em chunks novos. Não funciona em mundo superplano.

Ajustes (chance, distâncias, tamanho, velocidade) ficam no topo de `Buracos.java`.

## Compilar na nuvem (sem PC)
Envie o conteúdo desta pasta (incluindo `.github`) para um repositório no GitHub.
Abra a aba Actions, rode "Compilar mod" e baixe o artefato `mod` (o `.jar` vem dentro).
