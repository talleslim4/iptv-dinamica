package app.tvtiles.iptv;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Recebe uma lista de canais pelo navegador, na rede de casa.
 *
 * Com o app aberto, http://IP-DA-TV:8080 mostra uma página para enviar um
 * arquivo .m3u, colar o texto ou informar um link (quem baixa o link é a TV).
 * A lista fica em getFilesDir()/lista-enviada.txt, entra antes de todas as
 * outras no catálogo e a tela de canais recarrega sozinha.
 *
 * Só atende endereços da rede local (192.168.x, 10.x, 172.16-31.x).
 * Sem bibliotecas: ServerSocket e HTTP/1.0 na mão, um pedido por vez.
 */
public final class ListaRede {

    public static final int PORTA = 8080;

    private static final String TAG = "ListaRede";
    private static final String ARQUIVO = "lista-enviada.txt";
    private static final int LIMITE_BYTES = 8 * 1024 * 1024;

    /** Chamado (fora da thread principal) quando a lista muda. */
    public interface Ouvinte {
        void listaMudou();
    }

    private static ServerSocket servidor;
    private static Thread thread;
    private static volatile Ouvinte ouvinte;

    private ListaRede() {
    }

    // ------------------------------------------------------------------ uso pelo app

    public static synchronized void iniciar(Context contexto, Ouvinte quemAvisar) {
        ouvinte = quemAvisar;
        if (thread != null && thread.isAlive()) {
            return;
        }
        final Context app = contexto.getApplicationContext();
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                atender(app);
            }
        }, "ListaRede");
        thread.setDaemon(true);
        thread.start();
    }

    /** A tela que recarregava saiu: o servidor segue, só não avisa ninguém. */
    public static void soltarOuvinte() {
        ouvinte = null;
    }

    public static synchronized void parar() {
        ouvinte = null;
        if (servidor != null) {
            try {
                servidor.close();
            } catch (Exception ignored) {
            }
            servidor = null;
        }
        thread = null;
    }

    /** "http://192.168.2.41:8080", ou null sem rede. */
    public static String endereco() {
        String ip = ipLocal();
        return ip == null ? null : "http://" + ip + ":" + PORTA;
    }

    /** Canais da lista enviada (vazio se não houver). */
    public static List<Channel> canais(Context contexto) {
        String texto = lerArquivo(arquivo(contexto));
        if (texto == null) {
            return new ArrayList<>();
        }
        try {
            return ehCatalogo(texto) ? CatalogoSaimo.parse(texto) : M3uParser.parse(texto);
        } catch (Exception e) {
            Log.w(TAG, "lista enviada ilegível", e);
            return new ArrayList<>();
        }
    }

    // ------------------------------------------------------------------ servidor

    private static void atender(Context contexto) {
        try {
            ServerSocket s = new ServerSocket(PORTA);
            s.setReuseAddress(true);
            synchronized (ListaRede.class) {
                servidor = s;
            }
            Log.i(TAG, "ouvindo em " + endereco());
            while (!s.isClosed()) {
                Socket cliente;
                try {
                    cliente = s.accept();
                } catch (Exception fechado) {
                    break;
                }
                try {
                    cliente.setSoTimeout(30000);
                    responder(contexto, cliente);
                } catch (Exception e) {
                    Log.w(TAG, "pedido com erro", e);
                } finally {
                    try {
                        cliente.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "não consegui abrir a porta " + PORTA, e);
        }
    }

    private static void responder(Context contexto, Socket cliente) throws Exception {
        InputStream entrada = cliente.getInputStream();
        OutputStream saida = cliente.getOutputStream();

        if (!redeLocal(cliente.getInetAddress())) {
            enviar(saida, 403, "text/plain", "Só pela rede de casa.");
            return;
        }

        // Linha de pedido e cabeçalhos.
        String linha = lerLinha(entrada);
        if (linha == null) {
            return;
        }
        String[] partes = linha.split(" ");
        String metodo = partes.length > 0 ? partes[0] : "";
        String caminho = partes.length > 1 ? partes[1] : "/";
        int tamanho = 0;
        String cabecalho;
        while ((cabecalho = lerLinha(entrada)) != null && !cabecalho.isEmpty()) {
            int doisPontos = cabecalho.indexOf(':');
            if (doisPontos > 0 && cabecalho.substring(0, doisPontos).trim().equalsIgnoreCase("Content-Length")) {
                try {
                    tamanho = Integer.parseInt(cabecalho.substring(doisPontos + 1).trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (tamanho > LIMITE_BYTES) {
            enviar(saida, 413, "text/plain", "Lista grande demais (máximo 8 MB).");
            return;
        }

        if ("GET".equals(metodo)) {
            if (caminho.startsWith("/estado")) {
                enviar(saida, 200, "text/plain; charset=utf-8", estado(contexto));
            } else {
                enviar(saida, 200, "text/html; charset=utf-8", PAGINA);
            }
            return;
        }
        if (!"POST".equals(metodo)) {
            enviar(saida, 405, "text/plain", "Método não aceito.");
            return;
        }

        String corpo = new String(lerCorpo(entrada, tamanho), StandardCharsets.UTF_8);

        if (caminho.startsWith("/remover")) {
            boolean apagou = arquivo(contexto).delete();
            avisar();
            enviar(saida, 200, "text/plain; charset=utf-8",
                    apagou ? "Lista removida. A TV voltou às listas normais." : "Não havia lista enviada.");
            return;
        }

        String texto = corpo;
        if (caminho.startsWith("/link")) {
            String url = corpo.trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                enviar(saida, 400, "text/plain; charset=utf-8", "O link precisa começar com http:// ou https://");
                return;
            }
            texto = CatalogoRemoto.baixar(url);
            if (texto == null) {
                enviar(saida, 502, "text/plain; charset=utf-8", "A TV não conseguiu baixar esse link.");
                return;
            }
        } else if (!caminho.startsWith("/enviar")) {
            enviar(saida, 404, "text/plain", "Não encontrado.");
            return;
        }

        if (!texto.isEmpty() && texto.charAt(0) == 0xFEFF) {
            texto = texto.substring(1);
        }
        boolean catalogo = ehCatalogo(texto);
        if (!catalogo && !texto.contains("#EXTINF")) {
            enviar(saida, 400, "text/plain; charset=utf-8",
                    "Isso não parece uma lista M3U (falta #EXTINF) nem um catálogo (canal:/fonte:).");
            return;
        }
        List<Channel> lidos = catalogo ? CatalogoSaimo.parse(texto) : M3uParser.parse(texto);
        if (lidos.isEmpty()) {
            enviar(saida, 400, "text/plain; charset=utf-8", "Nenhum canal com endereço válido na lista.");
            return;
        }
        if (!gravarArquivo(arquivo(contexto), texto)) {
            enviar(saida, 500, "text/plain; charset=utf-8", "Não consegui gravar a lista na TV.");
            return;
        }
        avisar();
        enviar(saida, 200, "text/plain; charset=utf-8",
                "Lista recebida: " + lidos.size() + " canais. A TV já está recarregando.");
    }

    private static String estado(Context contexto) {
        File f = arquivo(contexto);
        if (!f.exists()) {
            return "Nenhuma lista enviada. A TV usa as listas normais do app.";
        }
        int canais = canais(contexto).size();
        String quando = new SimpleDateFormat("dd/MM 'às' HH:mm", Locale.getDefault())
                .format(new Date(f.lastModified()));
        return "Lista enviada em " + quando + ": " + canais + " canais ("
                + (f.length() / 1024) + " KB).";
    }

    private static void avisar() {
        Ouvinte o = ouvinte;
        if (o != null) {
            o.listaMudou();
        }
    }

    // ------------------------------------------------------------------ utilidades

    private static boolean ehCatalogo(String texto) {
        return !texto.contains("#EXTINF") && texto.contains("canal:") && texto.contains("fonte:");
    }

    private static File arquivo(Context contexto) {
        return new File(contexto.getFilesDir(), ARQUIVO);
    }

    private static String lerLinha(InputStream entrada) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream(128);
        int c;
        while ((c = entrada.read()) != -1) {
            if (c == '\n') {
                break;
            }
            if (c != '\r') {
                b.write(c);
            }
            if (b.size() > 8192) {
                break;
            }
        }
        if (c == -1 && b.size() == 0) {
            return null;
        }
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static byte[] lerCorpo(InputStream entrada, int tamanho) throws Exception {
        byte[] dados = new byte[Math.max(0, tamanho)];
        int lidos = 0;
        while (lidos < dados.length) {
            int n = entrada.read(dados, lidos, dados.length - lidos);
            if (n < 0) {
                break;
            }
            lidos += n;
        }
        if (lidos == dados.length) {
            return dados;
        }
        byte[] parcial = new byte[lidos];
        System.arraycopy(dados, 0, parcial, 0, lidos);
        return parcial;
    }

    private static void enviar(OutputStream saida, int codigo, String tipo, String corpo) throws Exception {
        byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
        String cabecalho = "HTTP/1.0 " + codigo + " " + (codigo == 200 ? "OK" : "Erro") + "\r\n"
                + "Content-Type: " + tipo + "\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        saida.write(cabecalho.getBytes(StandardCharsets.ISO_8859_1));
        saida.write(bytes);
        saida.flush();
    }

    private static boolean redeLocal(InetAddress endereco) {
        return endereco != null && (endereco.isSiteLocalAddress() || endereco.isLoopbackAddress()
                || endereco.isLinkLocalAddress());
    }

    private static String ipLocal() {
        try {
            for (NetworkInterface rede : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!rede.isUp() || rede.isLoopback()) {
                    continue;
                }
                for (InetAddress a : Collections.list(rede.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String lerArquivo(File f) {
        if (!f.exists()) {
            return null;
        }
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream((int) f.length());
            byte[] bloco = new byte[16 * 1024];
            int n;
            while ((n = in.read(bloco)) > 0) {
                b.write(bloco, 0, n);
            }
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean gravarArquivo(File f, String texto) {
        File temp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(texto.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
        return temp.renameTo(f);
    }

    // ------------------------------------------------------------------ página

    private static final String PAGINA = "<!DOCTYPE html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "<title>Canais TV · enviar lista</title><style>"
            + "body{font-family:system-ui,sans-serif;background:#0a0a0a;color:#eee;margin:0;padding:24px;max-width:640px}"
            + "h1{font-size:22px;margin:0 0 4px}p{color:#9ba0aa;margin:4px 0 16px}"
            + "section{background:#16161b;border-radius:10px;padding:16px;margin:0 0 14px}"
            + "h2{font-size:15px;margin:0 0 10px;color:#e8b33a}"
            + "input[type=text],textarea{width:100%;box-sizing:border-box;background:#0e0e12;color:#eee;"
            + "border:1px solid #333;border-radius:6px;padding:10px;font:14px monospace}"
            + "textarea{height:140px}button{margin-top:10px;background:#e8b33a;color:#111;border:0;"
            + "border-radius:6px;padding:10px 16px;font-weight:600;font-size:15px}"
            + "button.sec{background:#2a2a31;color:#eee}#msg{padding:12px;border-radius:8px;display:none;margin-bottom:14px}"
            + ".ok{background:#163d22;display:block!important}.erro{background:#4a1a1a;display:block!important}"
            + "</style></head><body>"
            + "<h1>Canais TV · enviar lista</h1><p id=\"estado\">…</p><div id=\"msg\"></div>"
            + "<section><h2>Arquivo .m3u do computador ou celular</h2>"
            + "<input type=\"file\" id=\"arq\" accept=\".m3u,.m3u8,.txt\"><br>"
            + "<button onclick=\"arquivo()\">Enviar arquivo</button></section>"
            + "<section><h2>Link da lista (a TV baixa)</h2>"
            + "<input type=\"text\" id=\"link\" placeholder=\"https://…/playlist.m3u\">"
            + "<button onclick=\"post('/link',document.getElementById('link').value)\">Baixar pela TV</button></section>"
            + "<section><h2>Colar o texto da lista</h2>"
            + "<textarea id=\"txt\" placeholder=\"#EXTM3U&#10;#EXTINF:-1,Canal&#10;http://…\"></textarea>"
            + "<button onclick=\"post('/enviar',document.getElementById('txt').value)\">Enviar texto</button></section>"
            + "<section><h2>Voltar ao normal</h2>"
            + "<button class=\"sec\" onclick=\"if(confirm('Remover a lista enviada?'))post('/remover','')\">Remover lista enviada</button>"
            + "</section><script>"
            + "function msg(t,ok){var m=document.getElementById('msg');m.textContent=t;m.className=ok?'ok':'erro';}"
            + "function estado(){var x=new XMLHttpRequest();x.open('GET','/estado');x.onload=function(){"
            + "document.getElementById('estado').textContent=x.responseText;};x.send();}"
            + "function post(c,corpo){msg('Enviando…',true);var x=new XMLHttpRequest();x.open('POST',c);"
            + "x.setRequestHeader('Content-Type','text/plain;charset=utf-8');"
            + "x.onload=function(){msg(x.responseText,x.status==200);estado();};"
            + "x.onerror=function(){msg('Sem resposta da TV. O app Canais TV está aberto?',false);};x.send(corpo);}"
            + "function arquivo(){var f=document.getElementById('arq').files[0];if(!f){msg('Escolha um arquivo.',false);return;}"
            + "var r=new FileReader();r.onload=function(){post('/enviar',r.result);};r.readAsText(f,'utf-8');}"
            + "estado();</script></body></html>";
}
