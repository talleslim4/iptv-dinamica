package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.List;

/**
 * Central de atualizações: mostra este aparelho, os apps dele e instala o que estiver
 * desatualizado ou faltando (APKs dos releases do iptv-dinamica no GitHub).
 */
public class CentralActivity extends Activity {

    private static final int FUNDO = Tema.MARINHO;
    private static final int DESTAQUE = Tema.CIANO;
    private static final int TEXTO = Tema.TEXTO;
    private static final int SUAVE = Tema.TEXTO_2;

    private final Handler tela = new Handler(Looper.getMainLooper());
    private LinearLayout corpo;
    private LinearLayout lista;
    private TextView estado;
    private Atualizacoes.Manifesto manifesto;
    private boolean baixando;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView rolagem = new ScrollView(this);
        rolagem.setBackgroundColor(FUNDO);
        corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        corpo.setPadding(dp(56), dp(44), dp(56), dp(44));
        rolagem.addView(corpo, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView titulo = texto("Central de atualizações", 26, TEXTO);
        titulo.setTypeface(Tema.display(this));
        corpo.addView(titulo);

        estado = texto("Procurando atualizações…", 18, SUAVE);
        estado.setPadding(0, dp(10), 0, dp(20));
        corpo.addView(estado);

        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        corpo.addView(lista);

        setContentView(rolagem);
        carregar();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Voltando do instalador ou da permissão: as versões instaladas podem ter mudado.
        if (manifesto != null && !baixando) mostrar();
    }

    private void carregar() {
        new Thread(() -> {
            Atualizacoes.Manifesto m = Atualizacoes.carregar(this);
            tela.post(() -> {
                manifesto = m;
                if (m == null) {
                    estado.setText("Não consegui ler a lista de atualizações. Confira a internet.");
                    Button tentar = botao("Tentar de novo", 0xFF2A2A31, TEXTO);
                    tentar.setOnClickListener(v -> {
                        lista.removeAllViews();
                        estado.setText("Procurando atualizações…");
                        carregar();
                    });
                    lista.addView(tentar, larguraCheia(dp(6)));
                    tentar.requestFocus();
                    return;
                }
                mostrar();
            });
        }, "central").start();
    }

    private void mostrar() {
        lista.removeAllViews();
        Atualizacoes.Aparelho aparelho = manifesto.aparelho(Atualizacoes.idDoAparelho(this, manifesto));
        estado.setText("Este aparelho: " + (aparelho == null ? "?" : aparelho.nome)
                + "   ·   " + Build.MODEL);

        Button primeiro = null;
        List<Atualizacoes.App> apps = manifesto.appsDe(aparelho);
        for (Atualizacoes.App app : apps) {
            int instalada = app.instalada(this);
            String rotuloInstalado = app.rotuloInstalado(this);
            String situacao;
            String acao = null;
            if (instalada < 0) {
                situacao = "não instalado · disponível " + app.rotulo;
                acao = "Instalar " + app.nome;
            } else if (instalada < app.versao) {
                situacao = "instalado " + rotuloInstalado + " · nova versão " + app.rotulo;
                acao = "Atualizar " + app.nome + " para " + app.rotulo;
            } else {
                situacao = "em dia (" + rotuloInstalado + ")";
            }
            TextView nome = texto(app.nome + " — " + situacao, 17, instalada >= app.versao ? TEXTO : DESTAQUE);
            nome.setPadding(0, dp(14), 0, dp(4));
            lista.addView(nome);
            if (!app.notas.isEmpty()) {
                TextView notas = texto(app.notas, 15, SUAVE);
                lista.addView(notas);
            }
            if (acao != null) {
                Button b = botao(acao, 0xFF3A2E10, DESTAQUE);
                b.setOnClickListener(v -> baixarEInstalar(app, b));
                lista.addView(b, larguraCheia(dp(8)));
                if (primeiro == null) primeiro = b;
            }
        }
        if (apps.isEmpty()) lista.addView(texto("Nenhum app cadastrado para este aparelho.", 18, SUAVE));

        TextView trocar = texto("Aparelho errado? Escolha qual é este:", 16, SUAVE);
        trocar.setPadding(0, dp(28), 0, dp(4));
        lista.addView(trocar);
        LinearLayout linha = new LinearLayout(this);
        linha.setOrientation(LinearLayout.HORIZONTAL);
        for (Atualizacoes.Aparelho a : manifesto.aparelhos) {
            boolean atual = aparelho != null && a.id.equals(aparelho.id);
            Button b = botao(a.nome, atual ? 0xFF3A2E10 : 0xFF2A2A31, atual ? DESTAQUE : TEXTO);
            b.setOnClickListener(v -> {
                Atualizacoes.escolherAparelho(this, a.id);
                mostrar();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(10);
            linha.addView(b, lp);
        }
        lista.addView(linha);

        Button fechar = botao("Voltar", 0xFF2A2A31, TEXTO);
        fechar.setOnClickListener(v -> finish());
        lista.addView(fechar, larguraCheia(dp(24)));
        (primeiro != null ? primeiro : fechar).requestFocus();
    }

    private void baixarEInstalar(Atualizacoes.App app, Button botao) {
        if (baixando) return;
        // Android 8+: o Canais precisa da permissão "instalar apps desconhecidos" uma vez.
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            estado.setText("Permita que o Canais TV instale apps (uma vez só) e volte aqui.");
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        baixando = true;
        botao.setText("Baixando " + app.nome + "…");
        new Thread(() -> {
            try {
                File apk = Atualizacoes.baixarApk(this, app, valor ->
                        tela.post(() -> botao.setText("Baixando " + app.nome + "… " + valor + "%")));
                tela.post(() -> {
                    baixando = false;
                    botao.setText("Instalando " + app.nome + "…");
                    Atualizacoes.instalar(this, apk);
                });
            } catch (Exception e) {
                tela.post(() -> {
                    baixando = false;
                    botao.setText("Falhou (" + e.getMessage() + "). Tentar de novo");
                });
            }
        }, "baixa-apk").start();
    }

    private TextView texto(String conteudo, int tamanho, int cor) {
        TextView t = new TextView(this);
        t.setText(conteudo);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, tamanho);
        t.setTextColor(cor);
        t.setTypeface(Tema.corpo(this));
        return t;
    }

    private Button botao(String texto, int fundo, int corTexto) {
        Button botao = new Button(this);
        botao.setText(texto);
        botao.setAllCaps(false);
        botao.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        botao.setTypeface(Tema.forte(this));
        // Ação / aparelho atual (vinha com texto ciano): mantém o ciano como destaque.
        boolean destaque = corTexto == DESTAQUE;
        android.content.res.ColorStateList cores = destaque
                ? new android.content.res.ColorStateList(
                        new int[][]{new int[]{android.R.attr.state_focused}, new int[]{}},
                        new int[]{Tema.SOBRE_CIANO, Tema.CIANO})
                : Tema.textoBotao(false);
        botao.setTextColor(cores);
        botao.setBackground(Tema.fundoBotao(this, false));
        botao.setFocusable(true);
        botao.setFocusableInTouchMode(false);
        botao.setPadding(dp(22), dp(12), dp(22), dp(12));
        botao.setOnFocusChangeListener((v, foco) -> {
            v.setAlpha(foco ? 1f : 0.85f);
        });
        return botao;
    }

    private LinearLayout.LayoutParams larguraCheia(int margemSuperior) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = margemSuperior;
        return lp;
    }

    private int dp(int valor) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, valor,
                getResources().getDisplayMetrics());
    }
}
