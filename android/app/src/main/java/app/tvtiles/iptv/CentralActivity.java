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
import android.view.View;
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
public class CentralActivity extends BaseActivity {

    private static final int FUNDO = Tema.MARINHO;
    private static final int DESTAQUE = Tema.CIANO;
    private static final int TEXTO = Tema.TEXTO;
    private static final int SUAVE = Tema.TEXTO_2;

    private final Handler tela = new Handler(Looper.getMainLooper());
    private LinearLayout corpo;
    private LinearLayout lista;
    private LinearLayout links;
    private LinearLayout aparelhos;
    private Button trocarCanais;
    private TextView estado;
    private boolean conferindo;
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

        links = new LinearLayout(this);
        links.setOrientation(LinearLayout.VERTICAL);
        corpo.addView(links);
        mostrarLinks(null);

        aparelhos = new LinearLayout(this);
        aparelhos.setOrientation(LinearLayout.VERTICAL);
        corpo.addView(aparelhos);

        Button fechar = botao("Voltar", 0xFF2A2A31, TEXTO);
        fechar.setOnClickListener(v -> finish());
        corpo.addView(fechar, larguraCheia(dp(24)));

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
        aparelhos.removeAllViews();
        aparelhos.addView(trocar);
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
        aparelhos.addView(linha);

        if (primeiro != null) primeiro.requestFocus();
        else if (!(getCurrentFocus() instanceof Button)) trocarCanais.requestFocus();
    }

    // ------------------------------------------------------------------ links das listas

    /** aviso: o que acabou de acontecer (ou null). */
    private void mostrarLinks(String aviso) {
        int foco = links.getFocusedChild() == null ? -1 : links.indexOfChild(links.getFocusedChild());
        links.removeAllViews();
        TextView titulo = texto("Listas", 20, TEXTO);
        titulo.setTypeface(Tema.display(this));
        titulo.setPadding(0, dp(28), 0, 0);
        links.addView(titulo);
        TextView resumo = texto(aviso != null ? aviso
                : "O link fica salvo. Se o dos canais não responder, o backup assume sozinho.", 16, aviso != null ? DESTAQUE : SUAVE);
        resumo.setPadding(0, dp(4), 0, 0);
        links.addView(resumo);
        linhaDoLink("Canais", Links.CANAIS);
        linhaDoLink("Filmes e séries", Links.FILMES);
        Button baixar = botao(conferindo ? "Baixando…" : "Baixar listas agora", 0xFF2A2A31, TEXTO);
        baixar.setOnClickListener(v -> {
            if (conferindo) return;
            emEspera("Baixando as listas…", () -> {
                Links.baixarAgora(this);
                if (Links.caiu(this, Links.CANAIS)) return "Pronto. O link dos canais não respondeu e o backup assumiu.";
                if (Links.caiu(this, Links.FILMES)) return "Os canais estão em dia. O link de filmes e séries não respondeu.";
                return "Pronto. As listas estão em dia.";
            });
        });
        links.addView(baixar, larguraCheia(dp(18)));
        if (foco >= 0) {
            View alvo = links.getChildAt(Math.min(foco, links.getChildCount() - 1));
            if (alvo == null || !alvo.requestFocus()) baixar.requestFocus();
        }
    }

    private void linhaDoLink(String nome, String tipo) {
        TextView t = texto(nome + " — " + Links.situacao(this, tipo), 17,
                Links.caiu(this, tipo) ? DESTAQUE : TEXTO);
        t.setPadding(0, dp(16), 0, dp(2));
        links.addView(t);
        TextView url = texto(Links.atual(this, tipo), 15, SUAVE);
        url.setSingleLine(true);
        url.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        links.addView(url);
        LinearLayout linha = new LinearLayout(this);
        Button trocar = botao("Trocar link", 0xFF2A2A31, TEXTO);
        trocar.setOnClickListener(v -> pedirLink(nome, tipo));
        if (Links.CANAIS.equals(tipo)) trocarCanais = trocar;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(10);
        linha.addView(trocar, lp);
        if (!Links.trocado(this, tipo).isEmpty()) {
            Button original = botao("Voltar ao link original", 0xFF2A2A31, TEXTO);
            original.setOnClickListener(v -> {
                if (conferindo) return;
                emEspera("Voltando ao link original…", () -> {
                    Links.trocar(this, tipo, "");
                    Links.baixarAgora(this);
                    return "Pronto. " + nome + ": voltou ao link original.";
                });
            });
            linha.addView(original, new LinearLayout.LayoutParams(lp));
        }
        LinearLayout.LayoutParams alto = larguraCheia(dp(8));
        links.addView(linha, alto);
    }

    private void pedirLink(String nome, String tipo) {
        if (conferindo) return;
        final android.widget.EditText campo = new android.widget.EditText(this);
        campo.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        campo.setSingleLine(true);
        campo.setText(Links.trocado(this, tipo).isEmpty() ? "https://" : Links.trocado(this, tipo));
        campo.setSelection(campo.length());
        campo.setTextColor(TEXTO);
        campo.setBackgroundColor(Tema.MARINHO);
        campo.setPadding(dp(16), dp(12), dp(16), dp(12));
        campo.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        final android.app.AlertDialog caixa = new android.app.AlertDialog.Builder(this)
                .setTitle("Novo link: " + nome)
                .setView(campo)
                .setPositiveButton("Salvar", (d, w) -> {
                    String link = Links.arrumar(tipo, campo.getText().toString());
                    if (link.isEmpty()) {
                        mostrarLinks("Esse endereço não está completo. O link de antes continua valendo.");
                        return;
                    }
                    emEspera("Conferindo o link novo…", () -> {
                        if (!Links.serve(tipo, link)) {
                            return "Não achei uma lista nesse link. O de antes continua valendo.";
                        }
                        Links.trocar(this, tipo, link);
                        Links.baixarAgora(this);
                        return "Link novo salvo. " + nome + " já usa ele.";
                    });
                })
                .setNegativeButton("Cancelar", null)
                .show();
        // O ✓ do teclado já salva: sem isto o foco ia parar em "Cancelar".
        campo.setOnEditorActionListener((v, acao, tecla) -> {
            if (tecla != null && tecla.getAction() != android.view.KeyEvent.ACTION_DOWN) return true;
            caixa.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            return true;
        });
    }

    private interface Tarefa {
        String fazer();
    }

    private void emEspera(String aviso, Tarefa tarefa) {
        conferindo = true;
        mostrarLinks(aviso);
        new Thread(() -> {
            String fim;
            try {
                fim = tarefa.fazer();
            } catch (Exception e) {
                fim = "Não deu certo. Confira a internet e tente de novo.";
            }
            final String resposta = fim;
            AjustesActivity.RECARREGAR = true;
            tela.post(() -> {
                conferindo = false;
                if (!isFinishing()) mostrarLinks(resposta);
            });
        }, "links").start();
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
