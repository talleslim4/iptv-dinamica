package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Página do filme no visual 8 bit (esboço "Detalhe"): capa grande à direita,
 * título, ano, gêneros, classificação e nota; Assistir/Continuar, Do início,
 * Minha lista; e as versões (dublado/legendado com a qualidade) para escolher.
 */
public class FilmeActivity extends Activity {

    /** O filme vem por aqui (mesmo processo); sem ele a tela fecha. */
    static Channel filme;

    private Channel canal;
    private LinearLayout botoes;
    private LinearLayout versoes;
    /** Versão marcada: "dub" ou "leg". */
    private String versao;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        canal = filme;
        if (canal == null) {
            finish();
            return;
        }
        versao = getSharedPreferences("filmes", MODE_PRIVATE).getString("versao", "dub");
        if (fontesDe("dub").isEmpty()) versao = "leg";
        if (fontesDe("leg").isEmpty()) versao = "dub";
        montar();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Voltou do player: o "Continuar de" muda.
        if (botoes != null) {
            montarBotoes();
            botoes.getChildAt(0).requestFocus();
        }
    }

    private List<Fonte> fontesDe(String qual) {
        List<Fonte> lista = new ArrayList<>();
        boolean temMarca = false;
        for (Fonte f : canal.fontes) {
            boolean dub = CatalogoFilmesSaimo.DUBLADO.equals(f.qualidade);
            boolean leg = CatalogoFilmesSaimo.LEGENDADO.equals(f.qualidade);
            if (dub || leg) temMarca = true;
            if (("dub".equals(qual) && dub) || ("leg".equals(qual) && leg)) lista.add(f);
        }
        // Filme sem marca de versão: todas as fontes valem como "dub".
        if (!temMarca && "dub".equals(qual)) lista.addAll(canal.fontes);
        return lista;
    }

    private void montar() {
        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Tema.MARINHO);

        // Capa grande à direita, com o marinho entrando por cima dela pela esquerda.
        ImageView capa = new ImageView(this);
        capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
        FrameLayout.LayoutParams lpCapa = new FrameLayout.LayoutParams(dp(420), -1);
        lpCapa.gravity = Gravity.END;
        raiz.addView(capa, lpCapa);
        if (canal.logo != null) {
            String grande = canal.logo.replace("/w185/", "/w342/");
            LogoLoader.get().carregar(grande, capa);
        }
        View veu = new View(this);
        veu.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Tema.MARINHO, 0xCC010D3C, 0x33010D3C}));
        FrameLayout.LayoutParams lpVeu = new FrameLayout.LayoutParams(dp(420), -1);
        lpVeu.gravity = Gravity.END;
        raiz.addView(veu, lpVeu);

        LinearLayout coluna = new LinearLayout(this);
        coluna.setOrientation(LinearLayout.VERTICAL);
        coluna.setPadding(dp(48), dp(30), dp(48), dp(24));
        FrameLayout.LayoutParams lpCol = new FrameLayout.LayoutParams(-1, -1);
        lpCol.rightMargin = dp(300);
        raiz.addView(coluna, lpCol);

        TextView voltar = texto("◀ Voltar", 15, Tema.TEXTO_2);
        voltar.setTypeface(Tema.pixel(this));
        coluna.addView(voltar);

        String nomeLimpo = canal.name.replaceAll(" \\(\\d{4}\\)$", "");
        TextView titulo = texto(nomeLimpo, 38, Tema.TEXTO);
        titulo.setTypeface(Tema.pixel(this));
        titulo.setMaxLines(2);
        titulo.setEllipsize(TextUtils.TruncateAt.END);
        titulo.setPadding(0, dp(10), 0, dp(8));
        coluna.addView(titulo);

        coluna.addView(linhaDados());

        botoes = new LinearLayout(this);
        botoes.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lpB = new LinearLayout.LayoutParams(-2, -2);
        lpB.topMargin = dp(26);
        coluna.addView(botoes, lpB);
        montarBotoes();

        TextView tituloVersao = texto("VERSÃO", 14, Tema.TEXTO_2);
        tituloVersao.setTypeface(Tema.pixel(this));
        tituloVersao.setPadding(0, dp(28), 0, dp(8));
        coluna.addView(tituloVersao);
        versoes = new LinearLayout(this);
        versoes.setOrientation(LinearLayout.HORIZONTAL);
        coluna.addView(versoes);
        montarVersoes();

        TextView dica = texto("O legendado já vem com a legenda na imagem. Se uma fonte falhar, "
                + "o app tenta a próxima sozinho.", 14, Tema.TEXTO_2);
        dica.setPadding(0, dp(16), 0, 0);
        coluna.addView(dica);

        setContentView(raiz);
        if (botoes.getChildCount() > 0) botoes.getChildAt(0).requestFocus();
    }

    /** "2023 · Drama, História" + selo da classificação + nota. */
    private View linhaDados() {
        LinearLayout linha = new LinearLayout(this);
        linha.setOrientation(LinearLayout.HORIZONTAL);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        String[] f = CatalogoRemoto.ficha(canal);
        StringBuilder t = new StringBuilder();
        java.util.regex.Matcher ano = java.util.regex.Pattern.compile("\\((\\d{4})\\)$").matcher(canal.name);
        if (f != null && !f[0].isEmpty()) t.append(f[0]);
        else if (ano.find()) t.append(ano.group(1));
        if (f != null && !f[3].isEmpty()) {
            if (t.length() > 0) t.append("  ·  ");
            String[] g = f[3].split("\\s*[,|/]\\s*");
            for (int i = 0; i < g.length && i < 3; i++) {
                if (i > 0) t.append(", ");
                t.append(g[i]);
            }
        }
        TextView dados = texto(t.toString(), 18, 0xFFDCE8FF);
        linha.addView(dados);
        if (f != null && !f[2].isEmpty()) {
            linha.addView(selo(f[2], corIdade(f[2]), f[2].equals("L") ? Tema.MARINHO : Tema.TEXTO));
        }
        if (tem4k()) linha.addView(selo("4K", Tema.CIANO, Tema.MARINHO));
        else {
            String q = Qualidade.selo(canal.fontes, null);
            if (!q.isEmpty()) linha.addView(selo(q, Tema.ELETRICO, Tema.TEXTO));
        }
        if (f != null && !f[1].isEmpty()) {
            try {
                double nota = Double.parseDouble(f[1].replace(',', '.'));
                if (nota > 0) {
                    TextView n = texto(String.format(Locale.ROOT, "★ %.1f", nota), 18, Tema.CIANO);
                    n.setTypeface(Tema.pixel(this));
                    n.setPadding(dp(14), 0, 0, 0);
                    linha.addView(n);
                }
            } catch (NumberFormatException ignorada) {
            }
        }
        return linha;
    }

    private boolean tem4k() {
        for (Fonte f : canal.fontes) {
            String u = (f.url + " " + f.qualidade).toLowerCase(Locale.ROOT);
            if (u.contains("4k") || u.contains("2160") || u.contains("uhd")) return true;
        }
        return false;
    }

    private static int corIdade(String c) {
        switch (c) {
            case "L": return 0xFF3FC75A;
            case "10": return 0xFF17A2E0;
            case "12": return 0xFFF2C200;
            case "14": return 0xFFF08A1C;
            case "16": return 0xFFE2342B;
            case "18": return 0xFF111111;
            default: return Tema.CARTAO;
        }
    }

    private TextView selo(String texto, int fundo, int cor) {
        TextView s = texto(texto, 15, cor);
        s.setTypeface(Tema.pixel(this));
        GradientDrawable d = new GradientDrawable();
        d.setColor(fundo);
        d.setStroke(dp(2), 0xFF000000);
        s.setBackground(d);
        s.setPadding(dp(8), dp(2), dp(8), dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(14);
        s.setLayoutParams(lp);
        return s;
    }

    private void montarBotoes() {
        botoes.removeAllViews();
        long parou = getSharedPreferences("posicoes", MODE_PRIVATE).getLong(canal.name, 0);
        if (parou > 0) {
            botoes.addView(botao("▶ Continuar de " + tempo(parou), true, v -> tocar(false)));
            botoes.addView(botao("Do início", false, v -> tocar(true)));
        } else {
            botoes.addView(botao("▶ Assistir", true, v -> tocar(false)));
        }
        boolean fav = Preferencias.ehFavorito(this, canal.name);
        botoes.addView(botao(fav ? "★ Na minha lista" : "+ Minha lista", false, v -> {
            Preferencias.alternar(this, canal.name);
            montarBotoes();
            botoes.getChildAt(botoes.getChildCount() - 1).requestFocus();
        }));
    }

    private void montarVersoes() {
        versoes.removeAllViews();
        addVersao("dub", "Dublado");
        addVersao("leg", "Legendado");
    }

    private void addVersao(String qual, String nome) {
        List<Fonte> lista = fontesDe(qual);
        if (lista.isEmpty()) return;
        String rotulo = (qual.equals(versao) ? "● " : "○ ") + nome + "  ·  "
                + lista.size() + (lista.size() == 1 ? " fonte" : " fontes");
        String q = Qualidade.selo(lista, null);
        if (!q.isEmpty()) rotulo += "  ·  " + q;
        TextView b = botao(rotulo, false, v -> {
            versao = qual;
            getSharedPreferences("filmes", MODE_PRIVATE).edit().putString("versao", qual).apply();
            montarVersoes();
            for (int i = 0; i < versoes.getChildCount(); i++) {
                if (qual.equals(versoes.getChildAt(i).getTag())) versoes.getChildAt(i).requestFocus();
            }
        });
        b.setTag(qual);
        if (qual.equals(versao)) b.setTextColor(Tema.CIANO);
        versoes.addView(b);
    }

    /** Botão 8 bit: cheio de ciano (principal) ou cartão; foco = borda ciano grossa. */
    private TextView botao(String texto, boolean principal, View.OnClickListener acao) {
        TextView b = texto(texto, 19, principal ? Tema.MARINHO : Tema.TEXTO);
        b.setTypeface(Tema.pixel(this));
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        b.setClickable(true);
        b.setPadding(dp(20), dp(11), dp(20), dp(11));
        StateListDrawable s = new StateListDrawable();
        GradientDrawable foco = new GradientDrawable();
        foco.setColor(principal ? Tema.CIANO : 0xFF07307F);
        foco.setStroke(dp(4), principal ? Tema.TEXTO : Tema.CIANO);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(principal ? 0xFF3FB4E0 : Tema.CARTAO);
        normal.setStroke(dp(4), 0xFF000000);
        s.addState(new int[]{android.R.attr.state_focused}, foco);
        s.addState(new int[]{}, normal);
        b.setBackground(s);
        b.setOnClickListener(acao);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(14);
        b.setLayoutParams(lp);
        return b;
    }

    private void tocar(boolean doInicio) {
        if (doInicio) getSharedPreferences("posicoes", MODE_PRIVATE).edit().remove(canal.name).apply();
        List<Fonte> lista = fontesDe(versao);
        if (lista.isEmpty()) lista = canal.fontes;
        Intent abrir = PlayerActivity.intentPara(this,
                new Channel(canal.name, canal.logo, canal.group, lista));
        abrir.putExtra(PlayerActivity.EXTRA_CHAVE, canal.name);
        PlayerActivity.zapLista = null;
        startActivity(abrir);
    }

    private static String tempo(long ms) {
        long s = ms / 1000;
        return s >= 3600
                ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private TextView texto(String conteudo, int tamanho, int cor) {
        TextView t = new TextView(this);
        t.setText(conteudo);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, tamanho);
        t.setTextColor(cor);
        return t;
    }

    private int dp(int v) {
        return Tela.dp(this, v);
    }
}
