package app.tvtiles.iptv;

import android.content.Context;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Deixa o HTTPS do Android 4.4 (API 19) falar com a internet de hoje:
 *
 *  1. TLS 1.1/1.2 existem mas vêm desligados nas conexões de cliente;
 *  2. as cifras modernas (ECDHE + AES-GCM) também — GitHub recusa o resto;
 *  3. o sistema (2018) não conhece as raízes atuais da Let's Encrypt
 *     (ISRG Root X1/X2), usadas por GitHub, github.io, pages.dev e ESPN.
 *     As raízes ficam em res/raw/raizes.pem e valem junto com as do sistema.
 *
 * Vale para todas as HttpsURLConnection do processo (listas, logos, agenda).
 */
final class Tls12 {

    private static final String TAG = "Tls12";
    private static boolean instalado;

    private Tls12() {
    }

    static synchronized void instalar(Context contexto) {
        if (instalado) {
            return;
        }
        try {
            // As raízes novas valem em qualquer versão: o Android 5.x (TV box S805) já tem TLS 1.2,
            // mas a loja de certificados dele também não conhece a ISRG Root X1 ("Trust anchor not found").
            TrustManager[] confianca = {new ConfiancaDupla(sistema(), embutidas(contexto))};
            SSLContext ssl;
            if (Build.VERSION.SDK_INT >= 21) {
                ssl = SSLContext.getInstance("TLS"); // TLS 1.2 e cifras modernas já vêm do sistema
            } else try {
                // Conscrypt embutido: TLS 1.3/1.2 com AES-GCM, que o OpenSSL do 4.4 não tem.
                java.security.Provider conscrypt = org.conscrypt.Conscrypt.newProvider();
                java.security.Security.insertProviderAt(conscrypt, 1);
                ssl = SSLContext.getInstance("TLS", conscrypt);
                Log.i(TAG, "usando Conscrypt");
            } catch (Throwable semConscrypt) {
                Log.w(TAG, "Conscrypt indisponível, ficando com o TLS do sistema", semConscrypt);
                ssl = SSLContext.getInstance("TLSv1.2");
            }
            ssl.init(null, confianca, null);
            // No 5+ as cifras e protocolos padrão já servem; forçar a lista inteira ligava
            // TLS_FALLBACK_SCSV e o servidor derrubava o handshake ("Handshake failed").
            HttpsURLConnection.setDefaultSSLSocketFactory(Build.VERSION.SDK_INT >= 21
                    ? ssl.getSocketFactory() : new Fabrica(ssl.getSocketFactory()));
            instalado = true;
            Log.i(TAG, "TLS 1.2, cifras modernas e raízes novas ligados");
        } catch (Exception e) {
            Log.w(TAG, "não consegui ligar TLS 1.2", e);
        }
    }

    // ------------------------------------------------------------------ confiança

    private static X509TrustManager sistema() throws Exception {
        TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init((KeyStore) null);
        return primeiro(f);
    }

    private static X509TrustManager embutidas(Context contexto) throws Exception {
        KeyStore loja = KeyStore.getInstance(KeyStore.getDefaultType());
        loja.load(null, null);
        CertificateFactory fabrica = CertificateFactory.getInstance("X.509");

        String pem;
        try (InputStream in = contexto.getResources().openRawResource(R.raw.raizes)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] bloco = new byte[8192];
            int n;
            while ((n = in.read(bloco)) > 0) {
                b.write(bloco, 0, n);
            }
            pem = new String(b.toByteArray(), StandardCharsets.US_ASCII);
        }

        int total = 0;
        int de = 0;
        while (true) {
            int ini = pem.indexOf("-----BEGIN CERTIFICATE-----", de);
            if (ini < 0) {
                break;
            }
            int fim = pem.indexOf("-----END CERTIFICATE-----", ini);
            if (fim < 0) {
                break;
            }
            String corpo = pem.substring(ini + 27, fim);
            byte[] der = Base64.decode(corpo, Base64.DEFAULT);
            X509Certificate cert = (X509Certificate) fabrica.generateCertificate(new ByteArrayInputStream(der));
            loja.setCertificateEntry("raiz" + total, cert);
            total++;
            de = fim + 25;
        }
        Log.i(TAG, total + " raízes embutidas");

        TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init(loja);
        return primeiro(f);
    }

    private static X509TrustManager primeiro(TrustManagerFactory f) {
        for (TrustManager t : f.getTrustManagers()) {
            if (t instanceof X509TrustManager) {
                return (X509TrustManager) t;
            }
        }
        throw new IllegalStateException("sem X509TrustManager");
    }

    /** Aceita a cadeia se as raízes do sistema OU as embutidas a validarem. */
    private static final class ConfiancaDupla implements X509TrustManager {
        private final X509TrustManager sistema;
        private final X509TrustManager extra;

        ConfiancaDupla(X509TrustManager sistema, X509TrustManager extra) {
            this.sistema = sistema;
            this.extra = extra;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] cadeia, String tipo) throws CertificateException {
            sistema.checkClientTrusted(cadeia, tipo);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] cadeia, String tipo) throws CertificateException {
            try {
                sistema.checkServerTrusted(cadeia, tipo);
            } catch (CertificateException semRaizNoSistema) {
                extra.checkServerTrusted(cadeia, tipo);
            }
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            X509Certificate[] a = sistema.getAcceptedIssuers();
            X509Certificate[] b = extra.getAcceptedIssuers();
            X509Certificate[] todos = new X509Certificate[a.length + b.length];
            System.arraycopy(a, 0, todos, 0, a.length);
            System.arraycopy(b, 0, todos, a.length, b.length);
            return todos;
        }
    }

    // ------------------------------------------------------------------ sockets

    /** Repassa para a fábrica do sistema, ligando TLS 1.2 e as cifras fortes em cada socket. */
    private static final class Fabrica extends SSLSocketFactory {
        private final SSLSocketFactory base;
        private String[] cifras;

        Fabrica(SSLSocketFactory base) {
            this.base = base;
        }

        private Socket ligar(Socket s) {
            if (!(s instanceof SSLSocket)) {
                return s;
            }
            SSLSocket ssl = (SSLSocket) s;

            List<String> suportados = Arrays.asList(ssl.getSupportedProtocols());
            List<String> protocolos = new ArrayList<>();
            for (String p : new String[]{"TLSv1.3", "TLSv1.2", "TLSv1.1", "TLSv1"}) {
                if (suportados.contains(p)) {
                    protocolos.add(p);
                }
            }
            ssl.setEnabledProtocols(protocolos.toArray(new String[0]));

            if (cifras == null) {
                cifras = escolherCifras(ssl.getSupportedCipherSuites());
            }
            if (cifras.length > 0) {
                ssl.setEnabledCipherSuites(cifras);
            }
            return ssl;
        }

        /** Fortes primeiro (ECDHE + GCM), depois ECDHE CBC, depois o resto que ainda é seguro. */
        private static String[] escolherCifras(String[] suportadas) {
            List<String> gcm = new ArrayList<>();
            List<String> ecdhe = new ArrayList<>();
            List<String> resto = new ArrayList<>();
            for (String c : suportadas) {
                if (c.contains("_NULL_") || c.contains("_anon_") || c.contains("EXPORT")
                        || c.contains("_DES_") || c.contains("RC4") || c.contains("_MD5")
                        || c.startsWith("SSL_") || c.contains("EMPTY_RENEGOTIATION")
                        || c.contains("SCSV")) {
                    continue;
                }
                if (c.startsWith("TLS_AES_") || c.startsWith("TLS_CHACHA20_")) {
                    gcm.add(0, c); // suítes do TLS 1.3
                } else if (c.contains("ECDHE") && (c.contains("GCM") || c.contains("CHACHA20"))) {
                    gcm.add(c);
                } else if (c.contains("ECDHE")) {
                    ecdhe.add(c);
                } else {
                    resto.add(c);
                }
            }
            List<String> todas = new ArrayList<>(gcm);
            todas.addAll(ecdhe);
            todas.addAll(resto);
            return todas.toArray(new String[0]);
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return base.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return base.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return ligar(base.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return ligar(base.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return ligar(base.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return ligar(base.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort)
                throws IOException {
            return ligar(base.createSocket(address, port, localAddress, localPort));
        }
    }
}
