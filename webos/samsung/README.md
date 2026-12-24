# Minha TV para Samsung (Tizen)

Usa os mesmos arquivos de `webos/app`. Pede Tizen 3.0 (TVs de 2017) ou mais novo. Ainda não rodou em TV real.

## Instalar (sem loja)

1. No PC: instale o Tizen Studio com as extensões de TV e **Samsung Certificate Extension**.
2. Na TV: Apps > App Settings, digite `12345`, ligue o **Developer mode**, informe o IP do PC e reinicie a TV.
3. No Tizen Studio: Tools > Device Manager > Remote Device Manager > `+`, com o IP da TV (porta 26101). Ligue a conexão.
4. Tools > Certificate Manager > `+` > Samsung > TV. Crie o certificado de autor e o de distribuidor, com o DUID da TV. Guarde uma cópia do certificado de autor.
5. No terminal, dentro da pasta que contém `MinhaTV`:

        tizen package -t wgt -s NOME_DO_PERFIL -- MinhaTV
        sdb devices
        tizen install -s SERIAL_DA_TV --name "Minha TV.wgt" -- MinhaTV
        tizen run -s SERIAL_DA_TV -p MinhaTV001.MinhaTV

   Confira o nome do `.wgt` que o primeiro comando mostrar. Erro 1010 costuma ser certificado sem o DUID desta TV.

A pasta `MinhaTV` é gerada por `python3 samsung/montar.py`.

## O que não é igual ao Android

É uma reescrita em HTML/JS: o APK não roda no Tizen. Não tem:

- as listas e o catálogo embutidos (a lista é informada em Ajustes; vem com vídeos de teste);
- agenda de jogos, Central de atualizações e o launcher Início TV;
- tela Kids separada (há a seção Infantil);
- sinopses para listas M3U (com conta Xtream, vêm do servidor);
- o que entrou no Android depois da 1.9.2: timer de sono, volume igual e retomada de arquivo no mesmo byte;
- Referer e User-Agent por fonte: página web não pode definir.
