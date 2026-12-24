# Minha TV para LG (webOS)

Para Samsung, veja `samsung/README.md`.

Port do app Android para webOS TV 3 ou mais novo, em HTML/JS (ES5, sem etapa de build).

- `app/config.js`: lista inicial. Vem com vídeos públicos de teste; a sua vai em Ajustes.
- `app/logica.js`: leitura de M3U, agrupamento e Xtream. Testes: `node testes/logica.test.js`.
- `app/app.js`: telas, foco do controle e player. `app/hls.min.js`: hls.js 1.7.5 (Apache-2.0).

## Gerar e instalar

    npm install -g @webos-tools/cli
    ares-package --no-minify app
    ares-install --device minhatv app.tvtiles.minhatv_1.1.0_all.ipk
    ares-launch --device minhatv app.tvtiles.minhatv

## Diferenças para o app Android

- Não há agenda esportiva, catálogo próprio, timer de sono, volume igual nem atualização pelo app.
- Páginas web não podem definir Referer e User-Agent: fontes que exigem isso ficam por último e podem não abrir.
