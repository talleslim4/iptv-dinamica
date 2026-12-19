# Lista de canais — como atualiza

O app junta **todas as listas num só catálogo**, pelo nome do canal:

1. **`assets/canais.m3u`** — playlist base, curada. É a ordem principal da lista.
2. **Listas da internet** (baixadas em paralelo, cada uma com cache de 6h em
   `Android/data/app.tvtiles.iptv/files/fonte-N.cache`):
   - `0` Saimo — `https://canais-saimo.pages.dev/catalogo.txt` (canais extras e espelhos)
   - `1` canais-m3u — `https://raw.githubusercontent.com/stream-net-lab/canais-m3u/main/catalogo.txt`
   - `2` Ramys — `https://raw.githubusercontent.com/Ramys/Iptv-Brasil-2026/master/Canais.m3u8`
   - `3` iptv-org — `https://raw.githubusercontent.com/iptv-org/iptv/master/streams/br.m3u`
   - `4` iptv-com — `https://raw.githubusercontent.com/iptv-com/iptv/main/lists/brazil.m3u`
   - `5` Free-TV — `https://raw.githubusercontent.com/Free-TV/IPTV/master/playlists/playlist_brazil.m3u8`

3. **`catalogo.txt` colocado à mão** em `Android/data/app.tvtiles.iptv/files/catalogo.txt`
   vence o passo 2 inteiro — serve para testar uma lista específica por `adb push`.

4. **Lista enviada pelo navegador** — com o app aberto (ou ainda na memória), abra
   `http://IP-DA-TV:8080` num celular/PC da mesma rede (o endereço aparece nos
   Ajustes e num aviso ao abrir o app). Dá para enviar arquivo `.m3u`, colar o
   texto ou passar um link que a própria TV baixa. Fica em
   `/data/data/app.tvtiles.iptv/files/lista-enviada.txt`, entra **antes** de
   todas as outras listas e a tela de canais recarrega sozinha. "Remover lista
   enviada" volta ao normal. Código: `ListaRede.java`.

Sem rede, cada fonte cai no seu próprio cache antigo; se nunca houve download,
ela é ignorada. Se nenhuma lista extra abrir, o app usa o `assets/catalogo.txt`
embutido (296 canais, 633 fontes, catálogo de 17/09/2026).

Nos **Ajustes** dá para desligar "Juntar listas da internet" (volta ao catálogo
embutido) e limpar a memória de fontes boas.

## Mesclagem

`MainActivity.mesclar` compara nomes sem caixa, sem acento e sem marcação de
qualidade (`"Band (720p)"`, `"Band FHD"` e `"Band"` são o mesmo canal), então o
mesmo canal não aparece duas vezes; todas as fontes encontradas entram como
espelho, até 24 por canal. A lista de canais mostra quantas fontes cada um tem
("SBT · 11 fontes").

## Failover inteligente

`RankingFontes` anota, por URL, quando a fonte abriu (latência medida + altura
do vídeo) e quando falhou. Na próxima abertura o player tenta:

1. fontes que funcionaram nas últimas 2 h, da melhor qualidade para a mais rápida;
2. fontes desconhecidas **na ordem do catálogo** (a lista curada/Saimo vem
   primeiro), para que um 1080p aleatório recém-baixado não passe na frente dela;
3. fontes que falharam nos últimos 20 min, por último.

O player desce sozinho para a próxima fonte quando a atual não prepara em 12 s,
abre mas não entrega imagem em 10 s, fica 15 s carregando/bufferizando, devolve
erro, para sozinho ou trava a imagem por 12 s. No controle: **◀ ▶** trocam de
fonte na hora, **OK** pausa/continua e **Voltar** sai.

## Quando precisa reinstalar

- Só mudou canal/fonte nas listas: não precisa. Basta reabrir o app com rede (ou
  apagar os `fonte-N.cache` para forçar na hora).
- Mudou código (por exemplo `CatalogoRemoto.java`): recompile e instale.

```powershell
cd iptv_tv
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:assembleRelease
```

APK gerado em `iptv_tv/app/build/outputs/apk/release/app-release.apk`.

Com a TV com depuração por rede ligada:

```powershell
.\scripts\instalar_tv.ps1 -Serial 192.168.2.xx:5555
```

## Organização das seções

As categorias do próprio catálogo viram as seções, traduzidas para português e
na ordem: TV Aberta, Notícias, Esportes, 24 Horas, Filmes, Séries,
Entretenimento, Infantil, Animação, Documentário, Música, Comédia, Cultura… e
"Outros canais" no fim. Grupos por marca das listas grandes (Discovery, HBO,
Telecine, Premiere, ESPN, Record, SBT, Globo, Band) caem no gênero equivalente.

## Busca de canais na TV

A coluna da esquerda tem a entrada **🔍 Buscar canais**:

- OK abre a tela de busca, já com o foco no teclado desenhado no app. O teclado
  do sistema Android TV não é mais usado — ele abria, mas o clique fechava a
  busca. Agora as setas andam pelas letras, OK digita, **Apagar** corrige,
  **Limpar** começa de novo e **Canais** desce para os resultados.
- Também aceita teclado físico/USB e os números do controle: as letras caem
  direto no campo (sem acento também acha, "globonews" acha "GloboNews").
- Setas sobem do teclado, OK num resultado abre o canal, OK longo marca/desmarca
  favorito, e a tecla SEARCH do controle também abre a busca de qualquer lugar.
- A busca usa a lista já carregada e já filtrada (respeita "ocultar adultos").
