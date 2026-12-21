# Handoff rápido: agregador de listas (para outro agente)

Objetivo: adicionar **fontes extras** (listas públicas/abertas) aos canais e filmes, com medição e nota de confiança, **sem apagar nada da nossa lista**.

## Regra de ouro
- `docs/playlist.m3u` (canais) e o ramo `filmes` (catálogo) continuam sendo a base.
- Nunca remover link nosso. Link externo entra só como fonte adicional do mesmo item.
- Link morto fica escondido, não apagado.

## Segurança (obrigatório)
- Só fontes públicas/abertas/gratuitas: iptv-org, FAST (Pluto/Samsung TV Plus/Plex etc.), transmissões oficiais.
- **Não** coletar Pastebin/Telegram/fóruns/afins: risco de logins de servidor pago vazados.
- Descartar na coleta qualquer link com `get.php`, `username=`, `password=` ou padrão `/usuario/senha/` (Xtream).
- Nunca publicar e-mail/credenciais; nunca o APK do Não Inviabilize.
- Publicação (push/release) só com OK do dono a cada vez.

## Chave de junção (não reescrever)
Usar a MESMA regra de nome em todos os lugares (senão duplica/canal não casa):
- Python: `gerar_guia.py` -> `partes()` / `chave()` / `candidatas()` (o agregador deve IMPORTAR daqui).
- Android: `android/app/src/main/java/app/tvtiles/iptv/Guia.java`.
- Roku: `roku/components/CarregaLista.brs` -> `partesGuia()` / `candidatas()`.
Filmes/séries: juntar por título + ano (normalização já usada pelo catálogo).

## Onde mexer (fase 1 = canais)
- `listas.json` (novo, raiz): cadastro das fontes (`id,tipo,url,confianca,estado`).
- `agregar_listas.py` (novo, raiz): baixa, filtra links proibidos, junta por `chave()`, grava saída.
- `medir_qualidade.py` (existe): estender para fontes de canais + histórico diário por link (ex.: últimos 7 dias).
- `.github/workflows/filmes.yml`: rodar `agregar_listas.py` antes da medição; `continue-on-error` + timeout como os outros.
- Saída: extras anexadas ao item existente; canais novos em "Descobertos" (só quando `ativa`).

## Confiança / ordem
- Por link: respondeu? tempo de início; resolução ffprobe (FHD>=1000, HD>=700, `max(altura, largura*9/16)`) e codec (HEVC/H.265 = marca ruim, vai pro fim em aparelho fraco); histórico (N de 7 dias).
- Ordem final: nosso link bom primeiro, depois externos por nota; morto some mas não apaga.
- Estado da fonte: `quarentena` (mede, não sai no app) -> `ativa` (3 medições em dias diferentes) -> `suspensa` (nota cai).

## Apps (fase 3)
- Android: `CatalogoRemoto.java/CarregaLista` ler extras+confiança; `Qualidade.java` somar confiança; `Sections.java` aba "Descobertos"; selo "FHD · 98%" em `GradeAoVivo.java/ChannelAdapter.java/FilmeActivity.java`.
- Roku: `CarregaLista.brs` anexar extras; `Catalogo.brs`/`ItemFilme.brs` selo.

Detalhe completo: `docs/ESPEC-agregador-listas.md`.
