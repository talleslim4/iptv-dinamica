package app.tvtiles.iptv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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

    private Inicio() {
    }

    static void montar(Context ctx, ScrollView tela, List<Section> secoes, List<Channel> todos, Abrir abrir) {
        tela.removeAllViews();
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
                float prog = 0f;
                try {
                    prog = Float.parseFloat(p[1]);
                } catch (NumberFormatException ignorada) {
                }
                fila.addView(poster(ctx, c, p[2], prog, abrir));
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
                for (int i = 0; i < vivos.size() && i < POR_FILEIRA; i++) fila.addView(canal(ctx, vivos.get(i), abrir));
            }
        }
        fileiraDe(ctx, coluna, achar(secoes, CatalogoRemoto.GRUPO_FILMES), "Filmes em alta", abrir);
        fileiraDe(ctx, coluna, achar(secoes, CatalogoRemoto.GRUPO_SERIES), "Séries em alta", abrir);
        fileiraDe(ctx, coluna, achar(secoes, Sections.GRUPO_INFANTIL), "Infantil", abrir);
    }

    private static Section achar(List<Section> secoes, String inicioTitulo) {
        for (Section s : secoes) {
            if (s.titulo.startsWith(inicioTitulo)) return s;
        }
        return null;
    }

    private static void fileiraDe(Context ctx, LinearLayout coluna, Section secao, String titulo, Abrir abrir) {
        if (secao == null || secao.canais.isEmpty()) return;
        LinearLayout fila = fileira(ctx, coluna, titulo);
        for (int i = 0; i < secao.canais.size() && i < POR_FILEIRA; i++) {
            Channel c = secao.canais.get(i);
            boolean vod = CatalogoRemoto.GRUPO_FILMES.equals(c.group) || CatalogoRemoto.GRUPO_SERIES.equals(c.group);
            fila.addView(vod ? poster(ctx, c, null, -1f, abrir) : canal(ctx, c, abrir));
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
        t.setTypeface(Tema.pixel(ctx));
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
    static View poster(Context ctx, Channel c, String sub, float progresso, Abrir abrir) {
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
        LogoLoader.get().carregar(c.logo, capa);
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
    static View canal(Context ctx, Channel c, Abrir abrir) {
        LinearLayout cartao = cartao(ctx, c, abrir);
        int largura = Tela.dp(ctx, 132);
        FrameLayout quadro = new FrameLayout(ctx);
        quadro.setBackgroundColor(Tema.CARTAO);
        int m = Tela.dp(ctx, 10);
        quadro.setPadding(m, m, m, m);
        ImageView logo = new ImageView(ctx);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        quadro.addView(logo, new FrameLayout.LayoutParams(-1, -1));
        LogoLoader.get().carregar(c.logo, logo);
        cartao.addView(quadro, new LinearLayout.LayoutParams(largura, largura * 9 / 16));
        TextView nome = new TextView(ctx);
        nome.setText(c.name.replaceAll("(?i)\\s*[\\[(](\\d{3,4}p|fhd|uhd|hd|sd|4k)[^)\\]]*[)\\]]?", "").trim());
        nome.setTextColor(Tema.TEXTO);
        nome.setTextSize(15);
        nome.setTypeface(Tema.pixel(ctx));
        nome.setSingleLine(true);
        nome.setEllipsize(TextUtils.TruncateAt.END);
        nome.setPadding(0, Tela.dp(ctx, 5), 0, 0);
        cartao.addView(nome, new LinearLayout.LayoutParams(largura, -2));
        return cartao;
    }

    /**
     * Guardado pelo player: chave = nome na lista (filme ou série),
     * valor = "progresso(0-1)|rótulo|quando".
     */
    static void lembrar(Context ctx, String chave, long pos, long total, String rotulo) {
        if (chave == null || total <= 0) return;
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        if (pos < 60000 || total - pos < 120000) {
            e.remove(chave);
        } else {
            e.putString(chave, (pos / (float) total) + "|" + (rotulo == null ? "" : rotulo)
                    + "|" + System.currentTimeMillis());
        }
        e.apply();
    }

    /** [chave, progresso, rótulo], do mais recente para o mais antigo. */
    private static List<String[]> continuar(Context ctx) {
        Map<String, ?> todos = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getAll();
        List<String[]> lista = new ArrayList<>();
        for (Map.Entry<String, ?> e : todos.entrySet()) {
            String[] v = String.valueOf(e.getValue()).split("\\|", -1);
            if (v.length < 3) continue;
            lista.add(new String[]{e.getKey(), v[0], v[1].isEmpty() ? null : v[1], v[2]});
        }
        Collections.sort(lista, (a, b) -> b[3].compareTo(a[3]));
        return lista;
    }
}
