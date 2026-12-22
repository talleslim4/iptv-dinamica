package app.tvtiles.iptv;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Filmes, Séries, Infantil e Minha lista em fileiras, como na Roku: atalhos (Buscar, A a Z),
 * Em alta, Lançamentos e uma fileira por gênero. O catálogo inteiro fica no "A a Z".
 */
final class Prateleiras {

    interface Acoes extends Inicio.Abrir {
        void buscar();

        void verTodos(Section secao);
    }

    private static final int POR_FILEIRA = 15;
    private static final String[] GENEROS = {"Ação", "Aventura", "Comédia", "Drama", "Terror",
            "Suspense", "Ficção científica", "Animação", "Romance", "Crime", "Família", "Documentário"};

    private Prateleiras() {
    }

    static void montar(Context ctx, ScrollView tela, Section secao, Acoes acoes) {
        tela.removeAllViews();
        Inicio.Preguica pre = new Inicio.Preguica(tela);
        LinearLayout coluna = new LinearLayout(ctx);
        coluna.setOrientation(LinearLayout.VERTICAL);
        coluna.setPadding(Tela.dp(ctx, 24), Tela.dp(ctx, 18), 0, Tela.dp(ctx, 24));
        tela.addView(coluna, new ViewGroup.LayoutParams(-1, -2));

        TextView titulo = new TextView(ctx);
        titulo.setText(SectionAdapter.limpo(secao.titulo));
        titulo.setTextColor(Tema.TEXTO);
        titulo.setTextSize(28);
        titulo.setTypeface(Tema.forte(ctx));
        coluna.addView(titulo);

        List<Channel> filmes = new ArrayList<>(), series = new ArrayList<>(), vivos = new ArrayList<>();
        for (Channel c : secao.canais) {
            if (CatalogoRemoto.GRUPO_FILMES.equals(c.group)) filmes.add(c);
            else if (CatalogoRemoto.GRUPO_SERIES.equals(c.group)) series.add(c);
            else vivos.add(c);
        }

        // Atalhos: buscar e o catálogo inteiro em ordem alfabética.
        LinearLayout atalhos = Inicio.fileira(ctx, coluna, "Explorar");
        atalhos.addView(atalho(ctx, "Buscar", acoes::buscar));
        if (secao.canais.size() > POR_FILEIRA) {
            atalhos.addView(atalho(ctx, "Todos de A a Z  ·  " + secao.canais.size(), () -> acoes.verTodos(secao)));
        }

        if (secao.titulo.equals(Sections.TITULO_MINHA_LISTA) || secao.titulo.equals(Sections.GRUPO_INFANTIL)) {
            boolean infantil = secao.titulo.equals(Sections.GRUPO_INFANTIL);
            fileira(ctx, coluna, infantil ? "Canais infantis ao vivo" : "Canais", vivos, acoes, pre);
            fileira(ctx, coluna, infantil ? "Filmes infantis" : "Filmes", filmes, acoes, pre);
            fileira(ctx, coluna, infantil ? "Séries e desenhos" : "Séries", series, acoes, pre);
            if (secao.canais.isEmpty()) {
                TextView vazio = new TextView(ctx);
                vazio.setText("Nada guardado ainda. Num canal, filme ou série, segure OK para guardar aqui.");
                vazio.setTextColor(Tema.TEXTO_2);
                vazio.setTextSize(18);
                vazio.setPadding(Tela.dp(ctx, 4), Tela.dp(ctx, 16), Tela.dp(ctx, 24), 0);
                coluna.addView(vazio);
            }
            pre.ativar();
            return;
        }

        // Filmes ou Séries: destaca os mais novos (antes pegava os primeiros do catálogo,
        // sem métrica real, então título antigo aparecia como "em alta").
        List<Channel> todos = secao.canais;
        fileira(ctx, coluna, "Mais recentes", Inicio.recentes(todos, POR_FILEIRA), acoes, pre);
        int ano = Calendar.getInstance().get(Calendar.YEAR);
        List<Channel> lancamentos = new ArrayList<>();
        Map<String, List<Channel>> porGenero = new LinkedHashMap<>();
        for (String g : GENEROS) porGenero.put(g, new ArrayList<>());
        for (Channel c : todos) {
            String[] f = CatalogoRemoto.ficha(c);
            int anoDele = anoDe(c, f);
            if (anoDele >= ano - 1 && lancamentos.size() < POR_FILEIRA) lancamentos.add(c);
            if (f == null || f[3].isEmpty()) continue;
            for (Map.Entry<String, List<Channel>> e : porGenero.entrySet()) {
                if (e.getValue().size() < POR_FILEIRA && f[3].contains(e.getKey())) e.getValue().add(c);
            }
        }
        fileira(ctx, coluna, "Lançamentos", lancamentos, acoes, pre);
        for (Map.Entry<String, List<Channel>> e : porGenero.entrySet()) {
            if (e.getValue().size() >= 4) fileira(ctx, coluna, e.getKey(), e.getValue(), acoes, pre);
        }
        pre.ativar();
    }

    private static int anoDe(Channel c, String[] ficha) {
        try {
            if (ficha != null && ficha[0].length() == 4) return Integer.parseInt(ficha[0]);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\((\\d{4})\\)$").matcher(c.name);
            if (m.find()) return Integer.parseInt(m.group(1));
        } catch (NumberFormatException ignorada) {
            // sem ano
        }
        return 0;
    }

    private static void fileira(Context ctx, LinearLayout coluna, String titulo, List<Channel> itens, Acoes acoes, Inicio.Preguica pre) {
        if (itens.isEmpty()) return;
        LinearLayout fila = Inicio.fileira(ctx, coluna, titulo);
        java.util.Set<String> vistos = new java.util.HashSet<>();
        for (int i = 0; i < itens.size() && vistos.size() < POR_FILEIRA; i++) {
            Channel c = itens.get(i);
            // O catálogo traz o mesmo título mais de uma vez (fontes diferentes): um cartão só.
            if (!vistos.add(c.name.replaceAll("\\s*[\\[(][^)\\]]*[)\\]]", "").trim().toLowerCase(java.util.Locale.ROOT))) continue;
            boolean vod = CatalogoRemoto.GRUPO_FILMES.equals(c.group) || CatalogoRemoto.GRUPO_SERIES.equals(c.group);
            fila.addView(vod ? Inicio.poster(ctx, c, null, -1f, acoes, pre) : Inicio.canal(ctx, c, acoes, pre));
        }
    }

    /** Cartão de ação (Buscar, A a Z) no tamanho de um canal 16:9. */
    private static View atalho(Context ctx, String texto, Runnable acao) {
        LinearLayout cartao = new LinearLayout(ctx);
        int p = Tela.dp(ctx, 5);
        cartao.setPadding(p, p, p, p);
        cartao.setFocusable(true);
        cartao.setClickable(true);
        cartao.setBackground(Inicio.moldura(ctx));
        cartao.setOnClickListener(v -> acao.run());
        TextView t = new TextView(ctx);
        t.setText(texto);
        t.setTextColor(Tema.TEXTO);
        t.setTextSize(17);
        t.setTypeface(Tema.forte(ctx));
        t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(Tema.ROYAL);
        t.setPadding(Tela.dp(ctx, 10), 0, Tela.dp(ctx, 10), 0);
        cartao.addView(t, new LinearLayout.LayoutParams(Tela.dp(ctx, 200), Tela.dp(ctx, 74)));
        return cartao;
    }
}
