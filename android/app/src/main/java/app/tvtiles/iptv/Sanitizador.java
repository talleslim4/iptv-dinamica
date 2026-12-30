package app.tvtiles.iptv;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/** Limpeza de textos e URLs que vem das APIs/catalogos externos. */
final class Sanitizador {
    private static final Pattern TAG = Pattern.compile("<[^>]*>");
    private static final Pattern ESPACOS = Pattern.compile("[\\s\\u00A0]+");
    private static final Pattern CONTROLE = Pattern.compile("[\\p{Cntrl}]");
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private Sanitizador() {
    }

    static String texto(String s) {
        if (s == null) return "";
        String t = TAG.matcher(s).replaceAll(" ");
        t = desescapar(t);
        t = CONTROLE.matcher(t).replaceAll(" ");
        t = t.replace('\u200B', ' ').replace('\uFEFF', ' ');
        t = ESPACOS.matcher(t).replaceAll(" ").trim();
        return t;
    }

    static String titulo(String s) {
        return texto(s);
    }

    static String desescapar(String s) {
        if (s == null) return "";
        return s.replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&#8211;", "-")
                .replace("&#8212;", "-")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&#038;", "&")
                .replace("&amp;", "&");
    }

    /** Devolve uma URL sem espacos/controle/entidades e com caracteres nao ASCII codificados. */
    static String url(String s) {
        if (s == null) return "";
        String u = desescapar(s).trim();
        if (u.isEmpty()) return "";
        if (u.startsWith("//")) u = "https:" + u;
        StringBuilder sb = new StringBuilder(u.length() + 16);
        for (int i = 0; i < u.length(); i++) {
            char ch = u.charAt(i);
            boolean seguro = ch > 0x20 && ch < 0x7F
                    && ch != '"' && ch != '<' && ch != '>' && ch != '\\' && ch != '^'
                    && ch != '`' && ch != '{' && ch != '}' && ch != '|';
            if (seguro) {
                sb.append(ch);
                continue;
            }
            String pedaco;
            if (Character.isHighSurrogate(ch) && i + 1 < u.length()) {
                pedaco = u.substring(i, i + 2);
                i++;
            } else {
                pedaco = String.valueOf(ch);
            }
            for (byte b : pedaco.getBytes(StandardCharsets.UTF_8)) {
                sb.append('%').append(HEX[(b >> 4) & 0xF]).append(HEX[b & 0xF]);
            }
        }
        return sb.toString();
    }

    /** Se a URL veio de um proxy de imagem (wsrv/images.weserv), recupera a original. */
    static String urlOriginal(String url) {
        if (url == null) return "";
        String u = url.trim();
        if ((u.contains("wsrv.nl") || u.contains("weserv.nl")) && u.contains("url=")) {
            int i = u.indexOf("url=") + 4;
            int j = u.indexOf('&', i);
            String valor = j < 0 ? u.substring(i) : u.substring(i, j);
            try {
                String dec = URLDecoder.decode(valor, "UTF-8");
                if (dec.startsWith("http")) return dec;
            } catch (Exception ignorada) {
            }
        }
        return u;
    }

    static String langLabel(String lang) {
        if (lang == null) return "";
        String l = lang.toLowerCase(Locale.ROOT);
        if (l.startsWith("pt")) return "Português";
        if (l.startsWith("en")) return "English";
        if (l.startsWith("es")) return "Español";
        if (l.equals("zh-hant")) return "中文 (Trad.)";
        if (l.startsWith("zh")) return "中文";
        if (l.startsWith("fr")) return "Français";
        if (l.startsWith("ja")) return "日本語";
        if (l.startsWith("ru")) return "Русский";
        if (l.startsWith("id")) return "Bahasa";
        if (l.startsWith("th")) return "ไทย";
        if (l.startsWith("vi")) return "Tiếng Việt";
        if (l.startsWith("ar")) return "العربية";
        return lang;
    }
}
