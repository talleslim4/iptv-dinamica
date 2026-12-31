package app.tvtiles.iptv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Tela Início: banner de lançamentos e fileiras horizontais.
 * Continuar assistindo, Ao vivo agora (favoritos), Filmes em alta, Séries em alta e Infantil.
 * Feita com views simples (sem RecyclerView) para continuar leve na TV box.
 */
final class Inicio {

    interface Abrir {
        void abrir(Channel canal);

        /** Segurou OK no cartão. continuar = cartão da fileira "Continuar assistindo". */
        default void segurar(Channel canal, View cartao, boolean continuar) {
        }
    }

    /** Itens por fileira: o resto fica na seção de cada um. */
    private static final int POR_FILEIRA = 16;
    static final String PREFS = "continuar";

    /** Ano no fim do nome, ex. "Duna (2024)". Compilado uma vez (usado em milhares de itens). */
    private static final java.util.regex.Pattern ANO_NOME = java.util.regex.Pattern.compile("\\((\\d{4})\\)\\s*$");
    private Inicio() {
    }

    /** Ano de lançamento pela ficha ou pelo "(AAAA)" no nome; 0 se desconhecido. */
    static int ano(Channel c) {
        String[] f = CatalogoRemoto.ficha(c);
        if (f != null && f[0].length() == 4) {
            try {
                return Integer.parseInt(f[0]);
            } catch (NumberFormatException ignorada) {
            }
        }
        java.util.regex.Matcher m = ANO_NOME.matcher(c.name);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignorada) {
            }
        }
        return 0;
    }

    /**
     * Os POR_FILEIRA títulos mais novos (ano desc). Antes a fileira "em alta" pegava os
     * primeiros do catálogo, sem métrica real, então coisa antiga (ex. Malhação) subia.
     * Itens sem ano conhecido entram depois, na ordem original. Fica guardado na seção:
     * a MainActivity chama em segundo plano, porque ordena o catálogo inteiro.
     */
    static List<Channel> recentes(Section secao) {
        if (secao.recentes != null) return secao.recentes;
        if (Loader.aparelhoFraco()) {
            // Stick fraco: últimos do catálogo (mais novos) invertidos,
            // sem ordenar a lista inteira.
            List<Channel> ultimos = new ArrayList<>();
            for (int i = secao.canais.size() - 1; i >= 0 && ultimos.size() < POR_FILEIRA; i--) {
                ultimos.add(secao.canais.get(i));
            }
            secao.recentes = ultimos;
            return secao.recentes;
        }
        List<Channel> itens = secao.canais;
        int limite = POR_FILEIRA;

        final Map<Channel, Integer> anos = new java.util.IdentityHashMap<>();
        List<Channel> comAno = new ArrayList<>();
        List<Channel> semAno = new ArrayList<>();
        for (Channel c : itens) {
            int a = ano(c);
            if (a > 0) {
                anos.put(c, a);
                comAno.add(c);
            } else {
                semAno.add(c);
            }
        }
        Collections.sort(comAno, (a, b) -> Integer.compare(anos.get(b), anos.get(a)));

        List<Channel> saida = new ArrayList<>(Math.min(limite, itens.size()));
        for (Channel c : comAno) {
            if (saida.size() >= limite) break;
            saida.add(c);
        }
        for (Channel c : semAno) {
            if (saida.size() >= limite) break;
            saida.add(c);
        }
        secao.recentes = saida;
        return saida;
    }

    /**
     * Carregamento preguiçoso dos pôsteres: só pede a imagem quando o card entra na
     * tela. Sem isso, cada fileira disparava até 16 downloads de uma vez (5 fileiras =
     * ~80 ao abrir), o que travava a TV box e fazia capas sumirem por timeout.
     * Reaproveita o {@link LogoLoader} (cache em memória + disco) e, como ele agora
     * adia falhas de rede em vez de bani-las, as capas que falham voltam ao rolar.
     */
    static final class Preguica {
        /** Uma só ativa por ScrollView: ao remontar, a anterior se solta (sem vazar listener). */
        private static final Map<ScrollView, Preguica> ATIVAS = new WeakHashMap<>();
        private final ScrollView raiz;
        private final List<ImageView> alvos = new ArrayList<>();
        private final List<String> urls = new ArrayList<>();
        private final Rect caixa = new Rect();
        private final Handler relogio = new Handler(Looper.getMainLooper());
        private final ViewTreeObserver.OnScrollChangedListener aoRolar = this::aoMover;
        private boolean vivo = true;
        private boolean agendado = false;
        private int passes = 0;

        Preguica(ScrollView raiz) {
            this.raiz = raiz;
        }

        /** Em vez de carregar já, guarda o alvo; a imagem vem quando ele aparecer. */
        void registrar(ImageView alvo, String url) {
            if (url == null || url.isEmpty()) {
                alvo.setTag(null);
                alvo.setImageDrawable(null);
                return;
            }
            alvos.add(alvo);
            urls.add(url);
        }

        /** Chamar depois de montar a tela: liga os listeners e faz a 1ª passada. */
        void ativar() {
            Preguica antiga = ATIVAS.put(raiz, this);
            if (antiga != null && antiga != this) antiga.soltar();
            raiz.getViewTreeObserver().addOnScrollChangedListener(aoRolar);
            raiz.post(this::aoMover); // após o 1º layout, carrega o que já está visível
        }

        /** Entraram cartões novos depois de ativar(). */
        void maisItens() {
            raiz.post(this::aoMover);
        }

        private void soltar() {
            vivo = false;
            ViewTreeObserver vto = raiz.getViewTreeObserver();
            if (vto.isAlive()) vto.removeOnScrollChangedListener(aoRolar);
            relogio.removeCallbacksAndMessages(null);
            alvos.clear();
            urls.clear();
        }

        private void aoMover() {
            passes = 8; // re-tenta por ~20 s após cada rolagem (cobre o adiamento de rede)
            verificar();
        }

        private void verificar() {
            agendado = false;
            if (!vivo) return;
            boolean faltaVisivel = false;
            for (int i = 0; i < alvos.size(); i++) {
                ImageView iv = alvos.get(i);
                if (iv.getDrawable() != null) continue;        // já tem capa
                if (!iv.getGlobalVisibleRect(caixa)) continue; // fora da tela: espera rolar
                faltaVisivel = true;
                String url = urls.get(i);
                // tag == url significa "pedindo agora"; só (re)pede quem está livre.
                if (!url.equals(iv.getTag())) LogoLoader.get().carregar(url, iv);
            }
            if (faltaVisivel && passes > 0 && !agendado) {
                passes--;
                agendado = true;
                relogio.postDelayed(this::verificar, 2500);
            }
        }
    }

    /** Carrega já (pre == null) ou adia para quando o card aparecer (lazy). */
    private static void carregarEm(Preguica pre, ImageView alvo, String url) {
        if (pre != null) pre.registrar(alvo, url);
        else LogoLoader.get().carregar(url, alvo);
    }

    static void montar(Context ctx, ScrollView tela, List<Section> secoes, List<Channel> todos, Abrir abrir, Abrir favoritar) {
        tela.removeAllViews();
        Preguica pre = new Preguica(tela);
        LinearLayout coluna = new LinearLayout(ctx);
        coluna.setOrientation(LinearLayout.VERTICAL);
        coluna.setPadding(0, Tema.margemY(ctx), 0, Tema.margemY(ctx));
        tela.addView(coluna, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (!Loader.aparelhoFraco()) {
            banner(ctx, tela, coluna, achar(secoes, CatalogoRemoto.GRUPO_FILMES), favoritar);
        }

        // Continuar assistindo: o que ficou pela metade, do mais recente para o mais antigo.
        List<String[]> pendentes = continuar(ctx);
        Map<String, Channel> porNome = new HashMap<>();
        if (!pendentes.isEmpty()) {
            java.util.Set<String> nomes = new java.util.HashSet<>();
            for (String[] p : pendentes) nomes.add(p[0]);
            for (Channel c : todos) {
                if (nomes.contains(c.name)) porNome.put(c.name, c);
            }
        }
        if (!pendentes.isEmpty()) {
            LinearLayout fila = fileira(ctx, coluna, "Continuar assistindo", Tela.segurar(ctx) + " para remover");
            int n = 0;
            for (String[] p : pendentes) {
                Channel c = porNome.get(p[0]);
                if (c == null) continue;
                // Entradas antigas não guardaram a capa: preenche com o pôster do catálogo,
                // para o card do launcher (ContinuarProvider) poder mostrar a arte real.
                if ((p.length < 5 || p[4].isEmpty()) && c.logo != null && !c.logo.isEmpty()) {
                    backfillCapa(ctx, p[0], c.logo);
                }
                float prog = 0f;
                try {
                    prog = Float.parseFloat(p[1]);
                } catch (NumberFormatException ignorada) {
                }
                View cartao = poster(ctx, c, p[2], prog, abrir, pre);
                cartao.setOnLongClickListener(v -> {
                    abrir.segurar(c, v, true);
                    return true;
                });
                fila.addView(cartao);
                if (++n >= POR_FILEIRA) break;
            }
            if (n == 0) coluna.removeViewAt(coluna.getChildCount() - 1);
        }

        // Ao vivo agora: os canais da Minha lista (filmes e séries dela ficam de fora).
        Section favoritos = achar(secoes, "★");
        if (favoritos != null) {
            List<Channel> vivos = new ArrayList<>();
            for (Channel c : favoritos.canais) {
                if (!CatalogoRemoto.GRUPO_FILMES.equals(c.group) && !CatalogoRemoto.GRUPO_SERIES.equals(c.group)) vivos.add(c);
            }
            if (!vivos.isEmpty()) {
                LinearLayout fila = fileira(ctx, coluna, "Ao vivo agora");
                for (int i = 0; i < vivos.size() && i < POR_FILEIRA; i++) fila.addView(canal(ctx, vivos.get(i), abrir, pre));
            }
        }
        fileiraDe(ctx, coluna, achar(secoes, CatalogoRemoto.GRUPO_FILMES), "Filmes recentes", abrir, pre, true);
        fileiraDe(ctx, coluna, achar(secoes, CatalogoRemoto.GRUPO_SERIES), "Séries recentes", abrir, pre, true);
        fileiraDe(ctx, coluna, achar(secoes, Sections.GRUPO_INFANTIL), "Infantil", abrir, pre, false);
        pre.ativar();
    }

    private static Section achar(List<Section> secoes, String inicioTitulo) {
        for (Section s : secoes) {
            if (s.titulo.startsWith(inicioTitulo)) return s;
        }
        return null;
    }

    private static void fileiraDe(Context ctx, LinearLayout coluna, Section secao, String titulo, Abrir abrir, Preguica pre, boolean porAno) {
        if (secao == null || secao.canais.isEmpty()) return;
        List<Channel> lista = porAno ? recentes(secao) : secao.canais;
        LinearLayout fila = fileira(ctx, coluna, titulo);
        for (int i = 0; i < lista.size() && i < POR_FILEIRA; i++) {
            Channel c = lista.get(i);
            boolean vod = CatalogoRemoto.GRUPO_FILMES.equals(c.group) || CatalogoRemoto.GRUPO_SERIES.equals(c.group);
            fila.addView(vod ? poster(ctx, c, null, -1f, abrir, pre) : canal(ctx, c, abrir, pre));
        }
    }

    // ------------------------------------------------------------ banner de lançamentos

    static final String BOTAO_LISTA = "banner_lista";
    private static final int DESTAQUES = 3;
    /** Lançamento aberto no banner; fica entre uma remontagem e outra. */
    private static int destaque;

    /**
     * Lançamentos do ano (os mais em alta, com capa). O foco nos cartões da direita troca o
     * título do banner; OK num cartão abre a página dele.
     */
    private static void banner(Context ctx, ScrollView tela, LinearLayout coluna, Section filmes, Abrir favoritar) {
        if (filmes == null) return;
        int esteAno = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR);
        final List<Channel> itens = new ArrayList<>();
        java.util.Set<String> vistos = new java.util.HashSet<>();
        // Na virada do ano ainda não há lançamentos do ano novo: completa com os do anterior.
        for (int a = esteAno; a >= esteAno - 1 && itens.size() < DESTAQUES; a--) {
            for (Channel c : filmes.canais) {
                if (c.logo == null || c.logo.isEmpty() || ano(c) != a || !vistos.add(c.name)) continue;
                itens.add(c);
                if (itens.size() == DESTAQUES) break;
            }
        }
        if (itens.isEmpty()) return;
        if (destaque >= itens.size()) destaque = 0;

        // No celular em paisagem a tela e menor (873x393 dp): banner compacto para nao
        // sobrepor os cartoes aos botoes nem cortar titulo/sinopse. Na TV fica como era.
        boolean compacto = ctx.getResources().getConfiguration().smallestScreenWidthDp < 500;
        float densidade = ctx.getResources().getDisplayMetrics().density;
        int larguraTelaDp = Math.round(ctx.getResources().getDisplayMetrics().widthPixels / densidade);
        int larguraBannerDp = Math.max(320, larguraTelaDp - SectionAdapter.LARGURA_DP
                - 2 * 36 - 1); // rail + margens de 36 dp + divisoria
        int cartaoLarguraDp = compacto ? 92 : 114;
        int seletorLarguraDp = itens.size() * (cartaoLarguraDp + 6);
        int textosLarguraDp = compacto
                ? Math.max(235, larguraBannerDp - seletorLarguraDp - 24) : 400;
        int alturaBannerDp = compacto ? 260 : 318;

        int raio = Tema.raioPainel(ctx);
        FrameLayout quadro = new FrameLayout(ctx);
        quadro.setBackground(Tema.forma(Tema.RAIL, raio));
        quadro.setForeground(Tema.forma(ctx, 0, raio, Tema.CONTORNO, 1));
        Tema.arredondar(quadro, raio);
        LinearLayout.LayoutParams lq = new LinearLayout.LayoutParams(-1, Tela.dp(ctx, alturaBannerDp));
        lq.leftMargin = Tema.margemX(ctx);
        lq.rightMargin = Tema.margemX(ctx);
        coluna.addView(quadro, lq);

        final ImageView arte = new ArteTopo(ctx);
        quadro.addView(arte, new FrameLayout.LayoutParams(Tela.dp(ctx, compacto ? 260 : 450), -1, Gravity.END));
        View veuLado = new View(ctx);
        veuLado.setBackground(Tema.veu(GradientDrawable.Orientation.LEFT_RIGHT, Tema.RAIL));
        FrameLayout.LayoutParams lv = new FrameLayout.LayoutParams(Tela.dp(ctx, compacto ? 160 : 290), -1, Gravity.END);
        lv.rightMargin = Tela.dp(ctx, compacto ? 60 : 162);
        quadro.addView(veuLado, lv);
        View veuBaixo = new View(ctx);
        veuBaixo.setBackground(Tema.veu(GradientDrawable.Orientation.BOTTOM_TOP, Tema.RAIL));
        quadro.addView(veuBaixo, new FrameLayout.LayoutParams(-1, Tela.dp(ctx, compacto ? 90 : 150), Gravity.BOTTOM));

        int p = Tela.dp(ctx, compacto ? 16 : 24);
        LinearLayout textos = new LinearLayout(ctx);
        textos.setOrientation(LinearLayout.VERTICAL);
        textos.setPadding(p, p, 0, p);
        quadro.addView(textos, new FrameLayout.LayoutParams(Tela.dp(ctx, textosLarguraDp), -1));
        LinearLayout selos = new LinearLayout(ctx);
        selos.setGravity(Gravity.CENTER_VERTICAL);
        final TextView lancamento = Tema.selo(ctx, "", Tema.CIANO, Tema.SOBRE_CIANO);
        selos.addView(lancamento);
        final TextView qualidade = Tema.texto(ctx, "", 12, Tema.CIANO, Tema.forte(ctx));
        qualidade.setPadding(Tela.dp(ctx, 9), 0, 0, 0);
        selos.addView(qualidade);
        textos.addView(selos);
        final TextView titulo = Tema.texto(ctx, "", compacto ? 24 : 34, Tema.TEXTO, Tema.display(ctx));
        titulo.setMaxLines(2);
        titulo.setEllipsize(TextUtils.TruncateAt.END);
        titulo.setPadding(0, Tela.dp(ctx, compacto ? 4 : 9), 0, Tela.dp(ctx, compacto ? 3 : 6));
        textos.addView(titulo);
        final TextView dados = Tema.umaLinha(Tema.texto(ctx, "", 14, Tema.TEXTO_2, Tema.forte(ctx)));
        textos.addView(dados);
        final TextView sinopse = Tema.texto(ctx, "", compacto ? 12 : 14, Tema.TEXTO_2, Tema.corpo(ctx));
        sinopse.setMaxLines(compacto ? 4 : 3);
        sinopse.setEllipsize(TextUtils.TruncateAt.END);
        sinopse.setPadding(0, Tela.dp(ctx, compacto ? 4 : 8), 0, 0);
        textos.addView(sinopse);
        textos.addView(new View(ctx), new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout botoes = new LinearLayout(ctx);
        final TextView assistir = Tema.botao(ctx, R.drawable.ic_play, compacto ? "Assistir" : "Assistir agora", true, v -> {
            FilmeActivity.filme = itens.get(destaque);
            ctx.startActivity(new android.content.Intent(ctx, FilmeActivity.class)
                    .putExtra(FilmeActivity.EXTRA_TOCAR, true));
        });
        botoes.addView(assistir);
        final TextView lista = Tema.botao(ctx, R.drawable.ic_mais, "Minha lista", false,
                v -> favoritar.abrir(itens.get(destaque)));
        lista.setTag(BOTAO_LISTA);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2);
        ll.leftMargin = Tela.dp(ctx, 9);
        botoes.addView(lista, ll);
        textos.addView(botoes);

        LinearLayout seletor = new LinearLayout(ctx);
        seletor.setOrientation(LinearLayout.VERTICAL);
        TextView rotulo = Tema.texto(ctx, compacto ? "Mais lançamentos" : "Mais lançamentos em destaque",
                12, Tema.TEXTO_2, Tema.forte(ctx));
        rotulo.setGravity(Gravity.END);
        rotulo.setPadding(0, 0, 0, Tela.dp(ctx, 6));
        seletor.addView(rotulo, new LinearLayout.LayoutParams(-1, -2));
        final LinearLayout cartoes = new LinearLayout(ctx);
        seletor.addView(cartoes);
        FrameLayout.LayoutParams ls = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        ls.rightMargin = Tela.dp(ctx, compacto ? 12 : 16);
        ls.bottomMargin = Tela.dp(ctx, compacto ? 12 : 18);
        if (itens.size() > 1) quadro.addView(seletor, ls);

        final Runnable pintar = () -> {
            Channel c = itens.get(destaque);
            titulo.setText(Poster.semAno(c.name));
            lancamento.setText("LANÇAMENTO " + ano(c));
            StringBuilder d = new StringBuilder(Poster.dados(c, 2));
            String[] f = CatalogoRemoto.ficha(c);
            if (f != null && !f[2].isEmpty()) d.append(" · ").append(FilmeActivity.idade(f[2]));
            dados.setText(d);
            String q = FilmeActivity.qualidade(c);
            qualidade.setText(q);
            CatalogoRemoto.sinopse(c, sinopse);
            boolean fav = Preferencias.ehFavorito(ctx, c.name);
            lista.setText(fav ? (compacto ? "Na lista" : "Na minha lista") : "Minha lista");
            Tema.icone(lista, fav ? R.drawable.ic_certo : R.drawable.ic_mais, lista.getTextColors(), 18);
            LogoLoader.get().carregar(LogoLoader.grande(c.logo), arte);
            for (int i = 0; i < cartoes.getChildCount(); i++) {
                boolean aberto = i == destaque;
                StateListDrawable fundo = new StateListDrawable();
                fundo.addState(new int[]{android.R.attr.state_focused},
                        Tema.forma(ctx, Tema.ATIVO, Tema.raioBotao(ctx), Tema.CIANO, 2));
                fundo.addState(new int[]{}, Tema.forma(ctx, aberto ? Tema.ATIVO : Tema.CARTAO,
                        Tema.raioBotao(ctx), Tema.CONTORNO, 1));
                cartoes.getChildAt(i).setBackground(fundo);
            }
        };
        for (int i = 0; i < itens.size(); i++) {
            final int qual = i;
            LinearLayout cartao = new LinearLayout(ctx);
            cartao.setGravity(Gravity.CENTER_VERTICAL);
            int m = Tela.dp(ctx, compacto ? 4 : 6);
            cartao.setPadding(m, m, m, m);
            cartao.setFocusable(true);
            cartao.setClickable(true);
            ImageView mini = new ImageView(ctx);
            mini.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Tema.arredondar(mini, Tela.dp(ctx, 5));
            LogoLoader.get().carregar(itens.get(i).logo, mini);
            cartao.addView(mini, new LinearLayout.LayoutParams(Tela.dp(ctx, compacto ? 20 : 28),
                    Tela.dp(ctx, compacto ? 30 : 42)));
            TextView nome = Tema.texto(ctx, Poster.semAno(itens.get(i).name), compacto ? 10 : 12,
                    Tema.TEXTO, Tema.forte(ctx));
            nome.setMaxLines(2);
            nome.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams ln = new LinearLayout.LayoutParams(0, -2, 1f);
            ln.leftMargin = Tela.dp(ctx, compacto ? 5 : 7);
            cartao.addView(nome, ln);
            cartao.setOnFocusChangeListener((v, foco) -> {
                if (!foco) return;
                tela.smoothScrollTo(0, 0);
                if (destaque != qual) {
                    destaque = qual;
                    pintar.run();
                }
            });
            cartao.setOnClickListener(v -> {
                FilmeActivity.filme = itens.get(qual);
                ctx.startActivity(new android.content.Intent(ctx, FilmeActivity.class));
            });
            LinearLayout.LayoutParams lc = new LinearLayout.LayoutParams(Tela.dp(ctx, cartaoLarguraDp), -2);
            if (i > 0) lc.leftMargin = Tela.dp(ctx, compacto ? 4 : 6);
            cartoes.addView(cartao, lc);
        }
        // Subir de uma fileira para o banner mostra o banner inteiro, não só os botões.
        View.OnFocusChangeListener aoTopo = (v, foco) -> {
            if (foco) tela.post(() -> tela.smoothScrollTo(0, 0));
        };
        assistir.setOnFocusChangeListener(aoTopo);
        lista.setOnFocusChangeListener(aoTopo);
        pintar.run();
    }

    /** Imagem que preenche a largura e corta por baixo: num pôster, o rosto fica no alto. */
    static final class ArteTopo extends ImageView {
        ArteTopo(Context ctx) {
            super(ctx);
            setScaleType(ScaleType.MATRIX);
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            android.graphics.drawable.Drawable d = getDrawable();
            if (d != null && d.getIntrinsicWidth() > 0) {
                float e = Math.max(getWidth() / (float) d.getIntrinsicWidth(),
                        getHeight() / (float) d.getIntrinsicHeight());
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.setScale(e, e);
                m.postTranslate((getWidth() - d.getIntrinsicWidth() * e) / 2f,
                        (getHeight() - d.getIntrinsicHeight() * e) * 0.18f);
                if (!m.equals(getImageMatrix())) setImageMatrix(m);
            }
            super.onDraw(canvas);
        }
    }

    // ------------------------------------------------------------ fileiras e cartões

    /** Título da fileira e a faixa que rola para o lado. */
    static LinearLayout fileira(Context ctx, LinearLayout coluna, String titulo) {
        return fileira(ctx, coluna, titulo, null);
    }

    static LinearLayout fileira(Context ctx, LinearLayout coluna, String titulo, String dica) {
        // Ao receber foco mostra a fileira inteira, com o título, e não só o cartão.
        LinearLayout bloco = new LinearLayout(ctx) {
            @Override
            public void requestChildFocus(View filho, View focado) {
                super.requestChildFocus(filho, focado);
                post(() -> requestRectangleOnScreen(new Rect(0, 0, getWidth(), getHeight())));
            }
        };
        bloco.setOrientation(LinearLayout.VERTICAL);
        TextView t = Tema.texto(ctx, titulo, 20, Tema.TEXTO, Tema.subtitulo(ctx));
        t.setPadding(Tema.margemX(ctx), Tela.dp(ctx, 22), 0, Tela.dp(ctx, 10));
        bloco.setTag(titulo);
        if (dica == null) {
            bloco.addView(t);
        } else {
            LinearLayout topo = new LinearLayout(ctx);
            topo.addView(t);
            TextView d = Tema.texto(ctx, dica, 13, Tema.TEXTO_2, Tema.corpo(ctx));
            d.setPadding(Tela.dp(ctx, 12), 0, 0, 0);
            topo.addView(d);
            bloco.addView(topo);
        }
        HorizontalScrollView rolagem = new HorizontalScrollView(ctx);
        rolagem.setHorizontalScrollBarEnabled(false);
        rolagem.setClipToPadding(false);
        LinearLayout fila = new LinearLayout(ctx);
        fila.setOrientation(LinearLayout.HORIZONTAL);
        fila.setPadding(Tema.margemX(ctx), 0, Tema.margemX(ctx) - Tela.dp(ctx, VAO_DP), 0);
        rolagem.addView(fila);
        bloco.addView(rolagem);
        coluna.addView(bloco);
        return fila;
    }

    /** Espaço entre cartões de uma fileira. */
    static final int VAO_DP = 15;

    static LinearLayout.LayoutParams medida(Context ctx, int largura, int altura) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Tela.dp(ctx, largura), Tela.dp(ctx, altura));
        lp.rightMargin = Tela.dp(ctx, VAO_DP);
        return lp;
    }

    /** Pôster 2:3 de filme ou série; com barra quando tem onde continuar. */
    static View poster(Context ctx, Channel c, String sub, float progresso, Abrir abrir, Preguica pre) {
        Poster p = new Poster(ctx);
        p.mostrar(c, sub, progresso, false);
        p.setForeground(Tema.anel(ctx, Tema.raioCartao(ctx)));
        p.setFocusable(true);
        p.setClickable(true);
        p.setOnClickListener(v -> abrir.abrir(c));
        p.setOnLongClickListener(v -> {
            abrir.segurar(c, v, false);
            return true;
        });
        p.setLayoutParams(medida(ctx, Poster.LARGURA_DP, Poster.ALTURA_DP));
        carregarEm(pre, p.capa, c.logo);
        return p;
    }

    /** Canal ao vivo: logo, selo, nome e o programa de agora com o andamento. */
    static View canal(Context ctx, Channel c, Abrir abrir, Preguica pre) {
        FrameLayout cartao = new FrameLayout(ctx);
        cartao.setBackground(Tema.fundoCartao(ctx));
        cartao.setFocusable(true);
        cartao.setClickable(true);
        cartao.setOnClickListener(v -> abrir.abrir(c));
        cartao.setOnLongClickListener(v -> {
            abrir.segurar(c, v, false);
            return true;
        });

        ImageView logo = new ImageView(ctx);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(-1, Tela.dp(ctx, 46));
        ll.topMargin = Tela.dp(ctx, 30);
        ll.leftMargin = Tela.dp(ctx, 24);
        ll.rightMargin = Tela.dp(ctx, 24);
        cartao.addView(logo, ll);
        carregarEm(pre, logo, c.logo);
        FrameLayout.LayoutParams lv = new FrameLayout.LayoutParams(-2, -2);
        lv.topMargin = Tela.dp(ctx, 8);
        lv.leftMargin = Tela.dp(ctx, 8);
        cartao.addView(Tema.seloVivo(ctx), lv);

        LinearLayout textos = new LinearLayout(ctx);
        textos.setOrientation(LinearLayout.VERTICAL);
        int p = Tela.dp(ctx, 12);
        textos.setPadding(p, 0, p, Tela.dp(ctx, 9));
        Guia.Programa agora = Guia.agoraEDepois(c)[0];
        BarraTempo barra = new BarraTempo(ctx, false);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-1, Tela.dp(ctx, 3));
        lb.bottomMargin = Tela.dp(ctx, 6);
        textos.addView(barra, lb);
        textos.addView(Tema.umaLinha(Tema.texto(ctx, GradeAoVivo.nomeLimpo(c.name), 15, Tema.TEXTO, Tema.forte(ctx))));
        LinearLayout linha = new LinearLayout(ctx);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        if (agora != null) {
            barra.setFracao(agora.progresso(System.currentTimeMillis() / 1000L));
            TextView hora = Tema.texto(ctx, agora.hora(), 12, Tema.TEXTO_2, Tema.mono(ctx));
            hora.setPadding(0, 0, Tela.dp(ctx, 6), 0);
            linha.addView(hora);
        } else {
            barra.setVisibility(View.INVISIBLE);
        }
        linha.addView(Tema.umaLinha(Tema.texto(ctx, agora != null ? agora.titulo : Sections.categoria(c),
                12, Tema.TEXTO_2, Tema.forte(ctx))));
        textos.addView(linha);
        cartao.addView(textos, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        cartao.setLayoutParams(medida(ctx, 168, 138));
        return cartao;
    }

    /**
     * Guardado pelo player: chave = nome na lista (filme ou série),
     * valor = "progresso(0-1)|rótulo|quando|capa". A capa (pôster) alimenta a
     * arte do card no launcher; os campos antigos (3) continuam sendo lidos.
     */
    static void lembrar(Context ctx, String chave, long pos, long total, String rotulo, String capa) {
        if (chave == null || total <= 0) return;
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        if (pos < 60000 || total - pos < 120000) {
            e.remove(chave);
        } else {
            e.putString(chave, (pos / (float) total) + "|" + (rotulo == null ? "" : rotulo)
                    + "|" + System.currentTimeMillis() + "|" + (capa == null ? "" : capa));
        }
        e.apply();
    }

    /** Tira o título da fileira. A posição do vídeo continua salva na página dele. */
    static void esquecer(Context ctx, String chave) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(chave).apply();
    }

    /** Onde está o foco nas fileiras, para repor depois de refazer a tela; null se está fora delas. */
    static Runnable guardarFoco(ScrollView tela) {
        View foco = tela.findFocus();
        if (foco == null || foco == tela || !(tela.getChildAt(0) instanceof ViewGroup)) return null;
        ViewGroup coluna = (ViewGroup) tela.getChildAt(0);
        View bloco = foco;
        while (bloco.getParent() != coluna) {
            if (!(bloco.getParent() instanceof View)) return null;
            bloco = (View) bloco.getParent();
        }
        final Object fileira = bloco.getTag();
        final int linha = coluna.indexOfChild(bloco);
        final int posicao = ((ViewGroup) foco.getParent()).indexOfChild(foco);
        return () -> focarNoLugar(tela, fileira, linha, posicao);
    }

    /**
     * Depois de refazer a tela, devolve o foco ao cartão que ficou no lugar do removido
     * (ou à fileira seguinte, se aquela acabou).
     */
    static void focarNoLugar(ScrollView tela, Object fileira, int linha, int posicao) {
        if (!(tela.getChildAt(0) instanceof LinearLayout)) return;
        LinearLayout coluna = (LinearLayout) tela.getChildAt(0);
        View bloco = fileira == null ? null : coluna.findViewWithTag(fileira);
        if (bloco instanceof LinearLayout) {
            ViewGroup fila = (ViewGroup) ((ViewGroup) ((LinearLayout) bloco).getChildAt(1)).getChildAt(0);
            if (fila.getChildCount() > 0) {
                fila.getChildAt(Math.min(posicao, fila.getChildCount() - 1)).requestFocus();
                return;
            }
        }
        for (int i = Math.min(linha, coluna.getChildCount() - 1); i >= 0; i--) {
            if (coluna.getChildAt(i).requestFocus()) return;
        }
    }

    /** Chave do último canal AO VIVO assistido (um só), para o card do launcher. */
    static final String CHAVE_AOVIVO = "#aovivo";

    /** Guarda o último canal ao vivo tocado: "nome|logo|quando". Sobrescreve o anterior. */
    static void lembrarAoVivo(Context ctx, String nome, String logo) {
        if (nome == null || nome.isEmpty()) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(CHAVE_AOVIVO, nome + "|" + (logo == null ? "" : logo)
                        + "|" + System.currentTimeMillis())
                .apply();
    }

    /** Grava a capa (pôster) numa entrada que não a tinha, preservando progresso|rótulo|quando. */
    static void backfillCapa(Context ctx, String chave, String capa) {
        if (chave == null || capa == null || capa.isEmpty()) return;
        SharedPreferences pr = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String v = pr.getString(chave, null);
        if (v == null) return;
        String[] f = v.split("\\|", -1);
        if (f.length >= 4 && !f[3].isEmpty()) return; // já tem capa
        String prog = f.length > 0 ? f[0] : "0";
        String rot = f.length > 1 ? f[1] : "";
        String quando = f.length > 2 ? f[2] : String.valueOf(System.currentTimeMillis());
        pr.edit().putString(chave, prog + "|" + rot + "|" + quando + "|" + capa).apply();
    }

    /** [chave, progresso, rótulo, quando, capa], do mais recente para o mais antigo. */
    private static List<String[]> continuar(Context ctx) {
        Map<String, ?> todos = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getAll();
        List<String[]> lista = new ArrayList<>();
        for (Map.Entry<String, ?> e : todos.entrySet()) {
            if (CHAVE_AOVIVO.equals(e.getKey())) continue; // canal ao vivo é só do launcher
            String[] v = String.valueOf(e.getValue()).split("\\|", -1);
            if (v.length < 3) continue;
            lista.add(new String[]{e.getKey(), v[0], v[1].isEmpty() ? null : v[1], v[2],
                    v.length > 3 ? v[3] : ""});
        }
        Collections.sort(lista, (a, b) -> b[3].compareTo(a[3]));
        return lista;
    }
}
