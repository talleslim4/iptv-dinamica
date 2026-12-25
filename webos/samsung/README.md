# Minha TV para Samsung (Tizen)

Usa os mesmos arquivos de `webos/app`. Pede Tizen 3.0 (TVs de 2017) ou mais novo. A versão 1.7.4 já vem com as mesmas fontes do app Android: canais ao vivo, extras, guia, filmes e séries com ordenação A–Z/ano, sinopse e reprodução mais rápida na TV (o vídeo começa a carregar na hora, todas as fontes são sondadas em paralelo e o app troca na hora para a primeira que responder vídeo, aprendendo quais servidores abrem rápido nesta TV). Em Filmes e Séries, o primeiro botão é o ano vigente (2026), já baixado em segundo plano ao abrir o app: centenas de títulos aparecem na hora, numa requisição só (veja `webos/README.md`).

## Instalar pelo terminal (sem loja)

No Windows, `instalar.bat` (ao lado da pasta `MinhaTV`) faz os passos 3 e 5 e instala a extensão de certificado. À mão, com o Tizen Studio em `C:\tizen-studio`.

1. Na TV: Apps > App Settings, digite `12345`, ligue o **Developer mode**, informe o IP do PC e reinicie a TV.
2. No PC: instale o `web-cli_Tizen_Studio_6.1` de https://download.tizen.org/sdk/Installer/tizen-studio_6.1/ e a extensão de certificado:

        C:\tizen-studio\package-manager\package-manager-cli.exe install --accept-license Certificate-Manager,cert-add-on

3. Conecte: `C:\tizen-studio\tools\sdb.exe connect IP_DA_TV` e confira com `sdb.exe devices`.
4. Abra o Certificate Manager > `+` > Samsung > TV e crie o perfil `minhatv` com o DUID da TV. É a única parte com janela, porque pede login na conta Samsung. Guarde uma cópia do certificado de autor.
5. Na pasta que contém `MinhaTV`:

        C:\tizen-studio\tools\ide\bin\tizen.bat package -t wgt -s minhatv -- MinhaTV
        move "MinhaTV\Minha TV.wgt" MinhaTV.wgt
        C:\tizen-studio\tools\ide\bin\tizen.bat install -s IP_DA_TV:26101 --name MinhaTV.wgt -- .
        C:\tizen-studio\tools\ide\bin\tizen.bat run -s IP_DA_TV:26101 -p MinhaTV001.MinhaTV

   Erro 1010 costuma ser certificado sem o DUID desta TV.

   Para atualizar, rode `instalar.bat` de novo: a instalação por cima mantém os favoritos e a configuração (não é preciso desinstalar).

A pasta `MinhaTV` é gerada por `python3 samsung/montar.py`.

## O que não é igual ao Android

É uma reescrita em HTML/JS: o APK não roda no Tizen. Não tem:

- agenda de jogos, Central de atualizações e o launcher Início TV;
- tela Kids separada (há a seção Infantil, com os canais infantis das fontes ao vivo);
- sinopses para listas M3U (no catálogo, vêm dos arquivos do Android; com conta Xtream, vêm do servidor);
- o que entrou no Android depois da 1.9.2: timer de sono, volume igual e retomada de arquivo no mesmo byte;
- Referer e User-Agent por fonte: página web não pode definir (essas fontes ficam por último);
- a lista Ramys entre as fontes ao vivo (76 MB; no navegador da TV não dá para baixar só um pedaço).
