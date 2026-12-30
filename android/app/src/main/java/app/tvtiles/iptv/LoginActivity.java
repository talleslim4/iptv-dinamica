package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Entrada na conta Xtream: servidor, usuário e senha.
 *
 * As credenciais ficam em SharedPreferences do próprio app (sandbox do Android),
 * nunca em assets nem em código. Aceita também vir por extras de Intent, o que
 * permite provisionar a TV por adb sem digitar no controle:
 *
 *   adb shell am start -n app.tvtiles.iptv/.LoginActivity \
 *       --es servidor http://servidor:porta --es usuario fulano --es senha 123
 */
public class LoginActivity extends BaseActivity {

    public static final String PREFS = "sessao";
    public static final String K_SERVIDOR = "servidor";
    public static final String K_USUARIO = "usuario";
    public static final String K_SENHA = "senha";
    public static final String K_MODO = "modo";
    public static final String MODO_CONTA = "conta";
    public static final String MODO_GRATIS = "gratis";

    private static final int FUNDO = Tema.MARINHO;
    private static final int CAMPO = Tema.CARTAO;
    private static final int TEXTO = Tema.TEXTO;
    private static final int SUAVE = Tema.TEXTO_2;

    private EditText campoServidor;
    private EditText campoUsuario;
    private EditText campoSenha;
    private TextView status;
    private Button botao;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        ScrollView rolagem = new ScrollView(this);
        rolagem.setBackgroundColor(FUNDO);
        rolagem.setFillViewport(true);

        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        int margem = dp(56);
        corpo.setPadding(margem, dp(48), margem, dp(48));
        rolagem.addView(corpo, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView titulo = new TextView(this);
        titulo.setText(android.text.Html.fromHtml(Tema.MARCA));
        titulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 46);
        titulo.setTextColor(TEXTO);
        titulo.setTypeface(Tema.logo(this));
        if (android.os.Build.VERSION.SDK_INT >= 21) titulo.setLetterSpacing(0.04f);
        corpo.addView(titulo);

        TextView subtitulo = new TextView(this);
        subtitulo.setText("Conta opcional: o app já funciona com a lista gratuita.\n"
                + "Se você tem um provedor Xtream, entre aqui e a lista de canais "
                + "vem direto do servidor, já com logos e categorias.");
        subtitulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        subtitulo.setTextColor(SUAVE);
        subtitulo.setPadding(0, dp(8), 0, dp(32));
        corpo.addView(subtitulo);

        campoServidor = campo(corpo, "Servidor", "http://servidor.com:8080",
                InputType.TYPE_TEXT_VARIATION_URI, prefs.getString(K_SERVIDOR, ""));
        campoUsuario = campo(corpo, "Usuário", "seu usuário",
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, prefs.getString(K_USUARIO, ""));
        campoSenha = campo(corpo, "Senha", "sua senha",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, prefs.getString(K_SENHA, ""));

        botao = new Button(this);
        botao.setText("Entrar");
        botao.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        botao.setTypeface(Tema.forte(this));
        botao.setTextColor(Tema.textoBotao(false));
        botao.setBackground(Tema.fundoBotao(this, false));
        botao.setFocusable(true);
        botao.setFocusableInTouchMode(false);
        botao.setPadding(dp(24), dp(14), dp(24), dp(14));
        LinearLayout.LayoutParams lpBotao = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpBotao.topMargin = dp(28);
        corpo.addView(botao, lpBotao);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        status.setTextColor(SUAVE);
        status.setPadding(0, dp(20), 0, 0);
        corpo.addView(status);

        botao.setOnClickListener(v -> conectar());

        Button semConta = new Button(this);
        semConta.setText("Continuar sem conta (lista gratuita)");
        semConta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        semConta.setTypeface(Tema.forte(this));
        semConta.setTextColor(Tema.textoBotao(false));
        semConta.setBackground(Tema.fundoBotao(this, false));
        semConta.setFocusable(true);
        semConta.setFocusableInTouchMode(false);
        semConta.setPadding(dp(20), dp(12), dp(20), dp(12));
        LinearLayout.LayoutParams lpSemConta = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpSemConta.topMargin = dp(14);
        corpo.addView(semConta, lpSemConta);

        semConta.setOnClickListener(v -> entrarSemConta());

        setContentView(rolagem);

        // Provisionamento por adb: preenche e já tenta entrar.
        Intent origem = getIntent();
        String s = origem.getStringExtra("servidor");
        String u = origem.getStringExtra("usuario");
        String p = origem.getStringExtra("senha");
        boolean provisionado = s != null && u != null && p != null;
        if (provisionado) {
            campoServidor.setText(s);
            campoUsuario.setText(u);
            campoSenha.setText(p);
            conectar();
        } else {
            // Foco no botão, não num campo: assim o teclado na tela não abre
            // sozinho e cobre justamente as opções de entrada.
            botao.requestFocus();
        }
    }

    private EditText campo(LinearLayout pai, String rotulo, String dica, int tipo, String valor) {
        TextView etiqueta = new TextView(this);
        etiqueta.setText(rotulo);
        etiqueta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        etiqueta.setTextColor(SUAVE);
        etiqueta.setPadding(0, dp(16), 0, dp(6));
        pai.addView(etiqueta);

        EditText campo = new EditText(this);
        campo.setHint(dica);
        campo.setHintTextColor(Tema.DICA);
        campo.setText(valor);
        campo.setTextColor(TEXTO);
        campo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        // singleLine antes do inputType: ele reescreve o tipo e desfaria a máscara.
        campo.setSingleLine(true);
        campo.setInputType(tipo);
        if ((tipo & InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0
                || (tipo & InputType.TYPE_NUMBER_VARIATION_PASSWORD) != 0) {
            campo.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        }
        android.graphics.drawable.StateListDrawable fundo = new android.graphics.drawable.StateListDrawable();
        fundo.addState(new int[]{android.R.attr.state_focused},
                Tema.forma(this, Tema.CARTAO_ALTO, Tema.raioBotao(this), Tema.CIANO, 2));
        fundo.addState(new int[]{}, Tema.forma(this, CAMPO, Tema.raioBotao(this), Tema.CONTORNO, 1));
        campo.setBackground(fundo);
        campo.setPadding(dp(18), dp(14), dp(18), dp(14));
        campo.setFocusable(true);
        campo.setFocusableInTouchMode(false);
        pai.addView(campo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return campo;
    }

    private void conectar() {
        final String servidor = campoServidor.getText().toString().trim();
        final String usuario = campoUsuario.getText().toString().trim();
        final String senha = campoSenha.getText().toString();

        if (servidor.isEmpty() || usuario.isEmpty() || senha.isEmpty()) {
            status.setTextColor(Tema.SOBRE_ERRO);
            status.setText("Preencha os três campos.");
            return;
        }

        botao.setEnabled(false);
        status.setTextColor(SUAVE);
        status.setText("Falando com o servidor…");

        new Thread(() -> {
            try {
                Xtream.Conta conta = Xtream.conta(servidor, usuario, senha);
                if (!conta.ativa) {
                    runOnUiThread(() -> {
                        botao.setEnabled(true);
                        status.setTextColor(Tema.SOBRE_ERRO);
                        status.setText("Conta não está ativa: " + conta.status);
                    });
                    return;
                }
                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putString(K_SERVIDOR, Xtream.base(servidor))
                        .putString(K_USUARIO, usuario)
                        .putString(K_SENHA, senha)
                        .putString(K_MODO, MODO_CONTA)
                        .apply();
                runOnUiThread(() -> {
                    status.setTextColor(Tema.CIANO);
                    status.setText("Conectado · " + conta.conexoes + " conexão(ões) permitida(s)");
                    startActivity(new Intent(this, MainActivity.class));
                    finish();
                });
            } catch (Exception erro) {
                runOnUiThread(() -> {
                    botao.setEnabled(true);
                    status.setTextColor(Tema.SOBRE_ERRO);
                    status.setText("Não conectou: " + mensagem(erro));
                });
            }
        }).start();
    }

    /**
     * Abre o app só com a lista embutida. As credenciais já salvas continuam
     * guardadas — voltar para a conta é digitar e tocar em "Entrar" de novo.
     */
    private void entrarSemConta() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(K_MODO, MODO_GRATIS)
                .apply();
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    private static String mensagem(Exception erro) {
        String texto = erro.getMessage();
        if (texto == null || texto.trim().isEmpty()) {
            texto = erro.getClass().getSimpleName();
        }
        return texto;
    }

    private int dp(int valor) {
        return (int) (valor * getResources().getDisplayMetrics().density);
    }
}
