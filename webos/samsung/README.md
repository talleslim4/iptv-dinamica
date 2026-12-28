# Minha TV para Samsung antigas (Tizen 2.3 / 2.4 / 3.0)

Branch `samsung-antigas`, derivado de `claude/samsung-tizen` (1.7.4). Usa os mesmos arquivos de `webos/app` (canais, guia, filmes e séries), mas troca o player: em Tizen 2.3/2.4 (TVs 2015/2016, série J/K) o `<video>` da web não toca HLS e não há Media Source Extensions, então o `hls.min.js` foi retirado e o vídeo passa a usar o **AVPlay nativo** (`webapis.avplay`, via `avplay-video.js`). O `config.xml` pede `required_version="2.3"` e só o privilégio `internet`.

## O que funciona

- **Canais ao vivo, guia, catálogo de filmes e séries, busca, favoritos e continuar assistindo**: são só HTTP e texto (`XMLHttpRequest` + `localStorage`), compatíveis com o WebKit antigo do Tizen 2.3. As mesmas fontes do branch `samsung-tizen` e do Android.
- **Reprodução de HLS (.m3u8) e MP4**: pelo AVPlay, com troca automática de fonte, retomada de filme e teclas de controle registradas (`MediaPlay`, `MediaPause`, etc.). O AVPlay usa a área 1920x900 para deixar a faixa de controles e a barra de progresso visíveis embaixo do vídeo.

## Limites reais

- **Tizen 2.3 (2015, série J) entende HLS até a versão 3 do protocolo.** Muitos links atuais usam `#EXT-X-VERSION:4+` ou segmentos fMP4 e podem dar erro nessa versão. Em **Tizen 2.4 (2016) e 3.0 (2017)** o suporte vai até HLS v7 e cobre a maioria dos links. O catálogo e a busca abrem normalmente em todos; o que pode faltar é decodificação de algum link mais novo nas 2015.
- **A barra de áudio/legenda avançada do hls.js não existe aqui** (o AVPlay do Tizen 2.x/3.0 não expõe troca de faixas pelo navegador). Play, pausa, busca, avançar/retornar e trocar de fonte funcionam.
- **TVs anteriores à série J (2014 ou mais velhas) não rodam Tizen**: usam o sistema Orsay/Smart TV antigo, sem widget `.wgt` e sem modo desenvolvedor. Esse branch não instala nelas; para essas TVs a saída é um TV box ligado no HDMI.
- Não testado em TV física: a adaptação foi feita contra a especificação oficial da Samsung (General Specifications e AVPlay API). Se algum modelo específico recusar a instalação ou um link não tocar, o `instalar.bat` mostra o motivo e vale ajustar o `config.xml`/`avplay-video.js` para esse modelo.

## Instalar pelo terminal (sem loja)

No Windows, `instalar.bat` (ao lado da pasta `MinhaTV`) faz os passos 3 e 5 e instala a extensão de certificado. À mão, com o Tizen Studio em `C:\tizen-studio`:

1. Na TV: Apps > App Settings, digite `12345`, ligue o **Developer mode**, informe o IP do PC e reinicie a TV.
2. No PC: instale o `web-cli_Tizen_Studio_6.1` de https://download.tizen.org/sdk/Installer/tizen-studio_6.1/ e a extensão de certificado:

        C:\tizen-studio\package-manager\package-manager-cli.exe install --accept-license Certificate-Manager,cert-add-on

   Se o `tizen package` reclamar do `required_version="2.3"`, instale também o SDK Tizen 2.3/2.4 no Package Manager.
3. Conecte: `C:\tizen-studio\tools\sdb.exe connect IP_DA_TV` e confira com `sdb.exe devices`.
4. Abra o Certificate Manager > `+` > Samsung > TV e crie o perfil `minhatv` com o DUID da TV. É a única parte com janela, porque pede login na conta Samsung. Guarde uma cópia do certificado de autor.
5. Na pasta que contém `MinhaTV`:

        C:\tizen-studio\tools\ide\bin\tizen.bat package -t wgt -s minhatv -- MinhaTV
        move "MinhaTV\Minha TV.wgt" MinhaTV.wgt
        C:\tizen-studio\tools\ide\bin\tizen.bat install -s IP_DA_TV:26101 --name MinhaTV.wgt -- .
        C:\tizen-studio\tools\ide\bin\tizen.bat run -s IP_DA_TV:26101 -p MinhaTV001.MinhaTV

   Erro 1010 costuma ser certificado sem o DUID desta TV.

   Para atualizar, rode `instalar.bat` de novo: a instalação por cima mantém os favoritos e a configuração (não é preciso desinstalar).

A pasta `MinhaTV` é gerada por `python3 samsung/montar.py` (ela troca o `index.html` e omite o `hls.min.js` do app comum).

## Diferenças para o branch `samsung-tizen`

| | `samsung-tizen` (1.7.4) | `samsung-antigas` |
| --- | --- | --- |
| Tizen exigido | 3.0+ | 2.3+ (2015 em diante) |
| Motor de vídeo | `<video>` + hls.js | `webapis.avplay` |
| HLS | hls.js (qualquer versão) | v3 no Tizen 2.3, v7 em 2.4/3.0 |
| Privilégios | internet, tv.inputdevice, application.launch | internet |
| Catálogo, canais, guia, busca | iguais | iguais |
