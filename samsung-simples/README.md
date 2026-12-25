# Samsung simples (variante)

Variante só para TV Samsung, com estes ajustes:

- Ao vivo com abas simples: Minha lista, Todos e grupos (Novelas, Notícias, Esportes, Infantil, Outros). Cada canal aparece em uma categoria só.
- Banner de canais no Início, com logo à esquerda e programa no ar à direita. Lista de canais do banner configurável em Ajustes.
- Ordenação de favoritos e atualização do programa assim que o guia carrega.

A pasta `webos/app` (LG e Samsung tradicional) não foi alterada.

Para montar o pacote: copie `app/` para `MinhaTV/`, remova `appinfo.json`, copie `samsung/config.xml` e `samsung/instalar.bat` para o pacote e rode `instalar.bat <IP da TV>`.
