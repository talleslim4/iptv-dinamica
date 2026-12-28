# Instalação no Samsung Orsay (Smart Hub → Develop)

Alvo: **Samsung UN40J5200AGXZD** (Orsay, 2015). O fluxo abaixo segue o
procedimento conhecido para widgets `type user` no Orsay (o mesmo usado por
instaladores comunitários como Emby/Jellyfin Orsay: **Develop → IP Setting →
User App Sync**). O passo a passo exato do menu pode variar um pouco conforme
firmware/região; não foi executado em TV física neste projeto.

> Não use `ares-cli`, `.wgt` nem Smart Development Mode do Tizen: são de outra
> plataforma. O Orsay instala por ZIP + `widgetlist.xml` em HTTP na porta 80.

## 1. Pré-requisitos

- PC com **Python 3** (para o servidor incluído; Pillow é opcional, só para o
  empacotador conferir ícones).
- PC e TV na **mesma rede local** (mesma faixa IP; sem isolamento de clientes
  no roteador / VLANs separadas).
- Porta **80/TCP** livre no PC e liberada no firewall do Windows para conexões
  da rede local.
- Saber o **IP do PC** na rede (ex.: `192.168.0.10`). Comandos:
  `ipconfig` (Windows) ou `ip -4 addr` (Linux).

## 2. Empacotar

O ZIP pronto já está em `orsay/dist/`, mas gere de novo com o IP do PC para o
`widgetlist.xml` sair com a URL certa (a TV busca `http://IP/widgetlist.xml`):

```powershell
python orsay\ferramentas\empacotar.py --host 192.168.0.10 --port 80
```

Saídas em `orsay/dist/`:

- `minha-tv-orsay-1.7.4-orsay.1.zip` — widget (24 arquivos, ~281 KB);
- `widgetlist.xml` — índice com o tamanho real e `<download>http://192.168.0.10/minha-tv-orsay-1.7.4-orsay.1.zip</download>`;
- `build-info.json` — SHA-256, entradas e metadados.

O ZIP é determinístico: reempacotar com os mesmos arquivos gera o mesmo
SHA-256.

## 3. Servir

Há duas maneiras equivalentes:

```powershell
# opção A: servidor incluído (regenera widgetlist.xml com o IP detectado, porta 80, empacota se faltar)
python orsay\ferramentas\servidor.py --host 192.168.0.10 --port 80
# opção B: servidor estático qualquer apontando para orsay\dist na porta 80
python -m http.server 80 --directory orsay\dist
```

O servidor incluído aceita `--bind 0.0.0.0` (padrão), `--dist pasta` e
`--sem-empacotar`. Se a porta 80 estiver ocupada (IIS, Skype, etc.), pare o
serviço que a usa — a TV Orsay procura na porta 80; `--port` diferente só serve
para teste no PC.

### Firewall do Windows

Na primeira execução o Windows pode perguntar; permita em **Redes privadas**.
Se não perguntar, crie a regra (PowerShell como administrador):

```powershell
New-NetFirewallRule -DisplayName "Minha TV Orsay - HTTP 80" -Direction Inbound -Protocol TCP -LocalPort 80 -Action Allow -Profile Private
```

### Teste rápido pelo PC

Abra no navegador do PC: `http://192.168.0.10/widgetlist.xml` (deve mostrar o
XML) e `http://192.168.0.10/minha-tv-orsay-1.7.4-orsay.1.zip` (deve baixar o
ZIP). O log do servidor mostra cada acesso.

## 4. Instalar na TV (Develop / User App Sync)

1. Ligue a TV na mesma rede do PC (Wi-Fi ou cabo).
2. Abra o **Smart Hub**.
3. Entre em **Develop** (em muitas versões: Smart Hub → botão **Tools/Ferramentas**
   → **Settings/Configurações** → **Develop**; ou `Ferramentas de
   Desenvolvimento` no menu do Smart Hub). Pode ser pedida a conta Samsung
   (mesmo uma conta gratuita) para habilitar o modo Develop.
4. Em **IP Setting / Configuração de IP**, informe o IP do PC
   (`192.168.0.10`) e confirme. A TV testa `http://192.168.0.10/widgetlist.xml`.
5. Volte ao Smart Hub e execute **User App Sync / Sincronizar apps do usuário**
   (em algumas versões: Smart Hub → Ferramentas → **User App Sync**; ou aparece
   automaticamente após o IP). A TV baixa o ZIP indicado em `<download>` e
   instala o widget **Minha TV**.
6. O ícone **Minha TV** aparece no Smart Hub (na área de apps do usuário ou no
   fim da lista). Abra-o.

No log do servidor você deve ver algo como:

```
GET /widgetlist.xml
GET /minha-tv-orsay-1.7.4-orsay.1.zip
```

Se a TV pedir para atualizar, aceite; para **reinstalar** depois de mudar o
código: reempacote, mantenha o servidor no ar e repita **User App Sync**
(algunas versões só atualizam se a versão em `config.xml` (`ver`) for maior —
se necessário, altere `<ver>` e `ORSay.VERSAO` juntos e reempacote).

## 5. Primeiro uso

- Sem lista configurada, o app abre com os **Vídeos de teste** embutidos
  (`LISTA_TESTE`) e a tela **Ajustes** fica acessível pelo menu.
- Em **Ajustes** escolha **Lista M3U**, **Conta Xtream** ou o catálogo padrão;
  preencha e selecione **Salvar e abrir**. O estado aparece em “Pronto: N
  itens.”.
- **Diagnóstico da TV** (em Ajustes) mostra o que a TV está usando: modo,
  APIs Legacy detectadas, armazenamento, teclas e o estado do player. Útil
  antes de abrir qualquer reprodução e ao relatar problemas.
- Controles: setas navegam, **OK** abre/confirma, **Voltar** retorna, **segure
  OK** (~0,7 s) para favoritar/remover; no player: OK pausa/continua, setas
  esquerda/direita trocam fonte (ou canal, em ao vivo), cima/baixo e CH±
  zapeiam, Voltar fecha, Recuar/Avançar buscam em filmes e séries.

## 6. Atualizar o app

1. Edite o código em `orsay/app/` (ou os metadados).
2. Se quiser distinguir a versão na TV, mude `config.xml` → `<ver>` e
   `app/js/config.js` → `ORSay.VERSAO` (o teste estático confere se são iguais).
3. `python orsay\ferramentas\empacotar.py --host SEU_IP --port 80`.
4. Reinicie/atualize o servidor (`servidor.py` regenera o `widgetlist.xml` com
   o novo nome/tamanho) e repita o **User App Sync** na TV.

## 7. Remover

- Na TV: Smart Hub → menu do app → excluir/desinstalar (se disponível na
  versão) ou desative o modo Develop e saia da conta.
- No PC: pare o servidor (Ctrl+C) e, se quiser, remova a regra de firewall
  criada.

## 8. O que pode dar errado (e o que olhar)

| Sintoma | Verificação |
| --- | --- |
| TV não acha o servidor em IP Setting | IP correto (`ipconfig`), mesma rede, firewall liberado, servidor rodando, teste `http://IP/widgetlist.xml` pelo celular/PC |
| Sync não baixa o ZIP | `http://IP/minha-tv-orsay-1.7.4-orsay.1.zip` abre no PC? o `size`/URL do `widgetlist.xml` batem com o arquivo? log do servidor mostra `GET /...zip`? |
| App instala mas abre em branco | veja [depuracao.md](depuracao.md); se a interface aparece, abra Ajustes → Diagnóstico da TV e confira `Modo` |
| Continua tocando a versão antiga | a TV pode manter cache do widget; repita User App Sync, aumente `<ver>`, reinicie a TV |
| TV em outra VLAN/rede de convidados | o Orsay não atravessa isolamento; conecte PC e TV no mesmo roteador/SSID |

## 9. Limites deste procedimento

- O fluxo foi montado a partir de documentos/instaladores Orsay conhecidos e do
  formato confirmado de `widgetlist.xml`; **não foi executado em uma TV
  UN40J5200AGXZD**. O passo a passo do menu pode variar conforme firmware e
  região.
- O servidor de instalação é HTTP (porta 80); não há HTTPS.
- Nada disso usa o SDK/emulador Orsay (não obtido/confirmado para Windows
  atual) nem ferramentas Tizen.
