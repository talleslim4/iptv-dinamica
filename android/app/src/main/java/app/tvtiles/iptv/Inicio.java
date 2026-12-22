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
 * Tela Início do visual 8 bit: fileiras horizontais como no esboço.
 * Continuar assistindo, Ao vivo agora (favoritos), Filmes em alta, Séries em alta e Infantil.
 * Feita com views simples (sem RecyclerView) para continuar leve na TV box.
 */
final class Inicio {

    interface Abrir {
        void abrir(Channel canal);
    }

    /** Itens por fileira: o resto fica na seção de cada um. */
    private static final int POR_FILEIRA = 16;
    static final String PREFS = "continuar";

    /** Ano no fim do nome, ex. "Duna (2024)". Compilado uma vez (usado em milhares de itens). */
    private static final java.util.regex.Pattern ANO_NOME = java.util.regex.Pattern.compile("\\((\\d{4})\\)\\s*$");
    /** Guarda o resultado de recentes() por lista: no resume a mesma lista não é reordenada de novo. */
    private static final Map<List<Channel>, List<Channel>> CACHE_RECENTES = new WeakHashMap<>();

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
     * Os `limite` títulos mais novos (ano desc). Antes a fileira "em alta" pegava os
     * primeiros do catálogo, sem métrica real, então coisa antiga (ex. Malhação) subia.
     * Itens sem ano conhecido entram depois, na ordem original. Resultado em cache por lista.
     */
    static List<Channel> recentes(List<Channel> itens, int limite) {
        List<Channel> pronto = CACHE_RECENTES.get(itens);
        if (pronto != null && pronto.size() == Math.min(limite, itens.size())) return pronto;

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
        CACHE_RECENTES.put(itens, saida);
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

    static void montar(Context ctx, ScrollView tela, List<Section> secoes, List<Channel> todos, Abrir abrir) {
        tela.removeAllViews();
        Preguica pre = new Preguica(tela);
        LinearLayout coluna = new LinearLayout(ctx);
        coluna.setOrientation(LinearLayout.VERTICAL);
        coluna.setPadding(Tela.dp(ctx, 24), Tela.dp(ctx, 18), 0, Tela.dp(ctx, 24));
        tela.addView(coluna, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Map<String, Channel> porNome = new HashMap<>();
        for (Channel c : todos) {
            if (CatalogoRemoto.GRUPO_FILMES.equals(c.group) || CatalogoRemoto.GRUPO_SERIES.equals(c.group)) {
                porNome.put(c.name, c);
            }
        }

        // Continuar assistindo: o que ficou pela metade, do mais recente para o mais antigo.
        List<String[]> pendentes = continuar(ctx);
        if (!pendentes.isEmpty()) {
            LinearLayout fila = fileira(ctx, coluna, "Continuar assistindo");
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
                fila.addView(poster(ctx, c, p[2], prog, abrir, pre));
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
        List<Channel> lista = porAno ? recentes(secao.canais, POR_FILEIRA) : secao.canais;
        LinearLayout fila = fileira(ctx, coluna, titulo);
        for (int i = 0; i < lista.size() && i < POR_FILEIRA; i++) {
            Channel c = lista.get(i);
            boolean vod = CatalogoRemoto.GRUPO_FILMES.equals(c.group) || CatalogoRemoto.GRUPO_SERIES.equals(c.group);
            fila.addView(vod ? poster(ctx, c, null, -1f, abrir, pre) : canal(ctx, c, abrir, pre));
        }
    }

    /** Título da fileira e a faixa que rola para o lado. */
    static LinearLayout fileira(Context ctx, LinearLayout coluna, String titulo) {
        LinearLayout bloco = new LinearLayout(ctx);
        bloco.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText(titulo);
        t.setTextColor(Tema.TEXTO);
        t.setTextSize(22);
        t.setTypeface(Tema.forte(ctx));
        t.setPadding(Tela.dp(ctx, 4), Tela.dp(ctx, 10), 0, Tela.dp(ctx, 4));
        bloco.addView(t);
        HorizontalScrollView rolagem = new HorizontalScrollView(ctx);
        rolagem.setHorizontalScrollBarEnabled(false);
        rolagem.setClipToPadding(false);
        LinearLayout fila = new LinearLayout(ctx);
        fila.setOrientation(LinearLayout.HORIZONTAL);
        rolagem.addView(fila);
        bloco.addView(rolagem);
        coluna.addView(bloco);
        return fila;
    }

    /** Borda ciano só no foco; canto reto (8 bit). */
    static StateListDrawable moldura(Context ctx) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable foco = new GradientDrawable();
        foco.setColor(0x3365D7FB);
        foco.setStroke(Tela.dp(ctx, 3), Tema.CIANO);
        s.addState(new int[]{android.R.attr.state_focused}, foco);
        s.addState(new int[]{}, new GradientDrawable());
        return s;
    }

    private static LinearLayout cartao(Context ctx, Channel c, Abrir abrir) {
        LinearLayout cartao = new LinearLayout(ctx);
        cartao.setOrientation(LinearLayout.VERTICAL);
        int p = Tela.dp(ctx, 5);
        cartao.setPadding(p, p, p, p);
        cartao.setFocusable(true);
        cartao.setClickable(true);
        cartao.setBackground(moldura(ctx));
        cartao.setOnClickListener(v -> abrir.abrir(c));
        return cartao;
    }

    /** Pôster 2:3 de filme ou série; com barra coral quando tem onde continuar. */
    static View poster(Context ctx, Channel c, String sub, float progresso, Abrir abrir, Preguica pre) {
        LinearLayout cartao = cartao(ctx, c, abrir);
        int largura = Tela.dp(ctx, 104);
        FrameLayout quadro = new FrameLayout(ctx);
        quadro.setBackgroundColor(Tema.CARTAO);
        TextView semCapa = new TextView(ctx);
        semCapa.setText(c.name);
        semCapa.setTextColor(Tema.TEXTO_2);
        semCapa.setTextSize(13);
        semCapa.setGravity(Gravity.CENTER);
        semCapa.setPadding(Tela.dp(ctx, 6), 0, Tela.dp(ctx, 6), 0);
        quadro.addView(semCapa, new FrameLayout.LayoutParams(-1, -1));
        ImageView capa = new ImageView(ctx);
        capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
        quadro.addView(capa, new FrameLayout.LayoutParams(-1, -1));
        carregarEm(pre, capa, c.logo);
        if (progresso >= 0f) {
            FrameLayout trilho = new FrameLayout(ctx);
            trilho.setBackgroundColor(0xFF000000);
            View feito = new View(ctx);
            feito.setBackgroundColor(Tema.CORAL);
            trilho.addView(feito, new FrameLayout.LayoutParams(
                    (int) (largura * Math.max(0.03f, Math.min(1f, progresso))), -1));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, Tela.dp(ctx, 6));
            lp.gravity = Gravity.BOTTOM;
            quadro.addView(trilho, lp);
        }
        cartao.addView(quadro, new LinearLayout.LayoutParams(largura, largura * 3 / 2));
        TextView titulo = new TextView(ctx);
        titulo.setText(c.name.replaceAll(" \\(\\d{4}\\)$", ""));
        titulo.setTextColor(Tema.TEXTO);
        titulo.setTextSize(13);
        titulo.setMaxLines(sub == null ? 2 : 1);
        titulo.setEllipsize(TextUtils.TruncateAt.END);
        titulo.setPadding(0, Tela.dp(ctx, 5), 0, 0);
        cartao.addView(titulo, new LinearLayout.LayoutParams(largura, -2));
        if (sub != null) {
            TextView s = new TextView(ctx);
            s.setText(sub);
            s.setTextColor(Tema.TEXTO_2);
            s.setTextSize(12);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            cartao.addView(s, new LinearLayout.LayoutParams(largura, -2));
        }
        return cartao;
    }

    /** Canal ao vivo: bloco 16:9 com o logo e o nome. */
    static View canal(Context ctx, Channel c, Abrir abrir, Preguica pre) {
        LinearLayout cartao = cartao(ctx, c, abrir);
        int largura = Tela.dp(ctx, 132);
        FrameLayout quadro = new FrameLayout(ctx);
        quadro.setBackgroundColor(Tema.CARTAO);
        int m = Tela.dp(ctx, 10);
        quadro.setPadding(m, m, m, m);
        ImageView logo = new ImageView(ctx);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        quadro.addView(logo, new FrameLayout.LayoutParams(-1, -1));
        carregarEm(pre, logo, c.logo);
        cartao.addView(quadro, new LinearLayout.LayoutParams(largura, largura * 9 / 16));
        TextView nome = new TextView(ctx);
        nome.setText(c.name.replaceAll("(?i)\\s*[\\[(](\\d{3,4}p|fhd|uhd|hd|sd|4k)[^)\\]]*[)\\]]?", "").trim());
        nome.setTextColor(Tema.TEXTO);
        nome.setTextSize(15);
        nome.setTypeface(Tema.forte(ctx));
        nome.setSingleLine(true);
        nome.setEllipsize(TextUtils.TruncateAt.END);
        nome.setPadding(0, Tela.dp(ctx, 5), 0, 0);
        cartao.addView(nome, new LinearLayout.LayoutParams(largura, -2));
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
